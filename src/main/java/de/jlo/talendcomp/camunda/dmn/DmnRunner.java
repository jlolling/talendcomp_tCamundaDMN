/**
 * Copyright 2021 Jan Lolling jan.lolling@gmail.com
 * 
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.jlo.talendcomp.camunda.dmn;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.ParseException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.camunda.bpm.dmn.engine.DmnDecision;
import org.camunda.bpm.dmn.engine.DmnDecisionLogic;
import org.camunda.bpm.dmn.engine.DmnDecisionResult;
import org.camunda.bpm.dmn.engine.DmnDecisionResultEntries;
import org.camunda.bpm.dmn.engine.DmnEngine;
import org.camunda.bpm.dmn.engine.DmnEngineConfiguration;
import org.camunda.bpm.dmn.engine.impl.DefaultDmnEngineConfiguration;
import org.camunda.bpm.dmn.engine.impl.DmnDecisionLiteralExpressionImpl;
import org.camunda.bpm.dmn.engine.impl.DmnDecisionTableImpl;
import org.camunda.bpm.dmn.engine.impl.DmnDecisionTableInputImpl;
import org.camunda.bpm.dmn.engine.impl.DmnDecisionTableOutputImpl;
import org.camunda.bpm.dmn.engine.impl.DmnExpressionImpl;
import org.camunda.bpm.dmn.engine.impl.DmnVariableImpl;
import org.camunda.bpm.dmn.engine.impl.spi.type.DmnDataTypeTransformer;
import org.camunda.bpm.dmn.engine.impl.type.DateDataTypeTransformer;
import org.camunda.bpm.dmn.engine.impl.type.DefaultDataTypeTransformerRegistry;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.camunda.bpm.engine.variable.value.TypedValue;

/**
 * Utility to run DMN decisions inside Talend
 * @author jan.lolling@gmail.com
 */
public class DmnRunner {
	
	private DmnEngine dmnEngine = null;
	private DmnDecision decision = null;
	private VariableMap variables = null;
	private DmnDecisionResult resultset = null;
	private DmnDecisionResultEntries oneResult = null;
	private boolean useCachedDecision = false;
	private static Map<String, CachedDecision> decisionMap = new ConcurrentHashMap<>();
	private List<DmnDecisionTableInputImpl> listDecisionTableInputs = null;
	private List<String> listDecisionOutputNames = null;
	private List<String> listTalendIncomingColumns = new ArrayList<>();
	private List<String> listTalendOutgoingColumns = new ArrayList<>();
	private boolean provideOneRecordIfNoDecsionResult = false;
	private boolean provideOneRecordIfNoDecsionResultDelivered = false;
	private int currentResultIndex = 0;
	private TypeUtil typeUtil = new TypeUtil();
	private boolean cacheResults = false;
	private int maxCachedResults = 10000;
	private Map<Map<String, Object>, DmnDecisionResult> resultCache = new LinkedHashMap<Map<String, Object>, DmnDecisionResult>(16, 0.75f, true) {
		private static final long serialVersionUID = 1L;
		@Override
		protected boolean removeEldestEntry(Map.Entry<Map<String, Object>, DmnDecisionResult> eldest) {
			return size() > maxCachedResults;
		}
	};
	
	/**
	 * a parsed decision together with the state of its source
	 */
	private static class CachedDecision {
		
		private final DmnDecision decision;
		private final String sourceState;
		
		private CachedDecision(DmnDecision decision, String sourceState) {
			this.decision = decision;
			this.sourceState = sourceState;
		}
		
	}
	
	/**
	 * The date type of Camunda does not accept LocalDate, but this is what the FEEL function date(...) provides.
	 * The own registry avoids changing the default registry, because this one is static.
	 */
	private static class LocalDateTypeTransformerRegistry extends DefaultDataTypeTransformerRegistry {
		
		private final DmnDataTypeTransformer dateTransformer = new DateDataTypeTransformer() {
			@Override
			public TypedValue transform(Object value) throws IllegalArgumentException {
				if (value instanceof LocalDate) {
					value = ((LocalDate) value).atStartOfDay();
				} else if (value instanceof String && GenericDateUtil.hasTimeZone((String) value)) {
					// Camunda ignores the time zone in texts
					try {
						value = GenericDateUtil.parseDate((String) value);
					} catch (ParseException e) {
						throw new IllegalArgumentException(e.getMessage(), e);
					}
				}
				return super.transform(value);
			}
		};
		
		@Override
		public DmnDataTypeTransformer getTransformer(String typeName) {
			if ("date".equals(typeName)) {
				return dateTransformer;
			}
			return super.getTransformer(typeName);
		}
		
	}
	
	public DmnRunner() {
		DefaultDmnEngineConfiguration config = (DefaultDmnEngineConfiguration) DmnEngineConfiguration.createDefaultDmnEngineConfiguration();
		config.getTransformer().setDataTypeTransformerRegistry(new LocalDateTypeTransformerRegistry());
		dmnEngine = config.buildEngine();
	}
	
	/**
	 * load the DMN rules from a resource
	 * @param decisionKey the decision key of the final decision table of the DMN
	 * @param resourceName
	 * @throws Exception
	 */
	public void loadDmnFromResource(String decisionKey, String resourceName) throws Exception {
		if (isEmpty(decisionKey)) {
			throw new IllegalArgumentException("decisionKey cannot be null or empty");
		}
		if (isEmpty(resourceName)) {
			throw new IllegalArgumentException("resourceName cannot be null or empty");
		}
		String decisionCacheKey = "resource:" + resourceName+"#"+decisionKey;
		decision = getCachedDecision(decisionCacheKey, "");
		if (decision != null) {
			inspectDecisionIO();
		}
		if (decision == null) {
			InputStream in = null;
			try {
				in = DmnRunner.class.getResourceAsStream(resourceName);
				if (in == null) {
					throw new Exception("Resource: " + resourceName + " not available");
				}
			} catch (Exception e) {
				throw new Exception("Load decision from resource: " + resourceName + " failed: " + e.getMessage(), e);
			}
			loadDecision(in, decisionKey, decisionCacheKey, "");
		}
	}

	/**
	 * load the DMN rules from a file
	 * @param decisionKey the decision key of the final decision table of the DMN
	 * @param path the path to the file
	 * @throws Exception
	 */
	public void loadDmnFromFile(String decisionKey, String path) throws Exception {
		if (isEmpty(decisionKey)) {
			throw new IllegalArgumentException("decisionKey cannot be null or empty");
		}
		if (isEmpty(path)) {
			throw new IllegalArgumentException("path cannot be null or empty");
		}
		String decisionCacheKey = "file:" + path+"#"+decisionKey;
		// a changed file must be parsed again
		File file = new File(path);
		String sourceState = file.lastModified() + "/" + file.length();
		decision = getCachedDecision(decisionCacheKey, sourceState);
		if (decision != null) {
			inspectDecisionIO();
		}
		if (decision == null) {
			InputStream in = null;
			try {
				File test = new File(path);
				if (test.canRead() == false) {
					throw new Exception("File: " + test.getAbsolutePath() + " does not exist or cannot be read");
				}
				in = Files.newInputStream(Paths.get(path), StandardOpenOption.READ);
				if (in == null) {
					throw new Exception("File with path: " + path + " cannot be read");
				}
			} catch (Exception e) {
				throw new Exception("Load decision file: " + path + " failed: " + e.getMessage(), e);
			}
			loadDecision(in, decisionKey, decisionCacheKey, sourceState);
		}
	}
	
	private DmnDecision getCachedDecision(String decisionCacheKey, String sourceState) {
		if (useCachedDecision) {
			CachedDecision cached = decisionMap.get(decisionCacheKey);
			if (cached != null && cached.sourceState.equals(sourceState)) {
				return cached.decision;
			}
		}
		return null;
	}
	
	private void loadDecision(InputStream in, String decisionKey, String decisionCacheKey, String sourceState) throws Exception {
		try {
			decision = dmnEngine.parseDecision(decisionKey, in);
			if (useCachedDecision) {
				decisionMap.put(decisionCacheKey, new CachedDecision(decision, sourceState));
			}
			inspectDecisionIO();
		} catch (Exception e) {
			throw new Exception("Load decision with key: " + decisionKey + " from: " + decisionCacheKey + " failed: " + e.getMessage(), e);
		} finally {
			if (in != null) {
				try {
					in.close();
				} catch (IOException ioe) {}
			}
		}
	}
	
	private void inspectDecisionIO() {
		if (decision == null) {
			throw new IllegalStateException("Decision not loaded");
		}
		listDecisionTableInputs = null;
		listDecisionOutputNames = null;
		DmnDecisionLogic l = decision.getDecisionLogic();
		if (l instanceof DmnDecisionTableImpl) {
			DmnDecisionTableImpl dti = (DmnDecisionTableImpl) l;
			listDecisionTableInputs = dti.getInputs();
			listDecisionOutputNames = new ArrayList<>();
			for (DmnDecisionTableOutputImpl output : dti.getOutputs()) {
				listDecisionOutputNames.add(output.getOutputName());
			}
		} else if (l instanceof DmnDecisionLiteralExpressionImpl) {
			DmnVariableImpl variable = ((DmnDecisionLiteralExpressionImpl) l).getVariable();
			if (variable != null) {
				listDecisionOutputNames = new ArrayList<>();
				listDecisionOutputNames.add(variable.getName());
			}
		}
	}
	
	/**
	 * clears the former values. Must be performed before loading a new schema record
	 */
	public void clearVariables() {
		if (variables != null) {
			variables.clear();
			variables = null;		
		}
		resultset = null;
		currentResultIndex = 0;
		provideOneRecordIfNoDecsionResultDelivered = false;
		oneResult = null;
	}

	/**
	 * adds a new input value
	 * @param variableName
	 * @param value
	 */
	public void addInputValue(String variableName, Object value) {
		if (isEmpty(variableName)) {
			throw new IllegalArgumentException("variableName cannot be null or empty");
		}
		if (variables == null) {
			variables = Variables.putValue(variableName, value);
		} else {
			variables.putValue(variableName, value);
		}
	}
	
	/**
	 * checks if the input variables from the decision have corresponding incoming schema columns
	 * @throws Exception if it is not the case
	 */
	public void validateInputVariables() throws Exception {
		if (listTalendIncomingColumns == null) {
			throw new Exception("No Talend schema variables as input are set!");
		}
		if (listDecisionTableInputs != null) {
			StringBuilder sb = new StringBuilder();
			for (DmnDecisionTableInputImpl input : listDecisionTableInputs) {
				String key = null;
				DmnExpressionImpl ex = input.getExpression();
				if (ex != null) {
					key = ex.getExpression();
				}
				if (isEmpty(key)) {
					key = input.getInputVariable();
				}
				if (listTalendIncomingColumns.contains(key) == false) {
					if (sb.length() > 0) {
						sb.append("\n");
					}
					sb.append("Decisions input: " + key + " has no corresponding Talend incoming schema column");
				}
			}
			if (sb.length() > 0) {
				throw new Exception(sb.toString());
			}
		}
	}
	
	/**
	 * add a Talend schema input variable for the validation for later validation
	 * @param schemaOutputColumn
	 */
	public void addAvailableInputVariable(String schemaInputColumn) {
		if (isEmpty(schemaInputColumn)) {
			throw new IllegalArgumentException("schemaInputColumn cannot be null or empty");
		}
		listTalendIncomingColumns.add(schemaInputColumn);
	}
	
	/**
	 * add a Talend schema output variable for the validation for later validation
	 * @param schemaOutputColumn
	 */
	public void addExpectedOutputVariable(String schemaOutputColumn) {
		if (isEmpty(schemaOutputColumn)) {
			throw new IllegalArgumentException("schemaOutputColumn cannot be null or empty");
		}
		listTalendOutgoingColumns.add(schemaOutputColumn);
	}

	/**
	 * checks if the Talend output variables have a corresponding output variable in the decision
	 * @throws Exception if it is not the case
	 */
	public void validateOutputVariables() throws Exception {
		if (listTalendOutgoingColumns == null) {
			throw new Exception("No Talend schema variables as output are set!");
		}
		if (listDecisionOutputNames != null) {
			StringBuilder sb = new StringBuilder();
			for (String name : listTalendOutgoingColumns) {
				if (listDecisionOutputNames.contains(name) == false) {
					if (sb.length() > 0) {
						sb.append("\n");
					}
					sb.append("Talend outgoing schema column: " + name + " has no output variable within the decision: " + decision.getKey());
				}
			}
			if (sb.length() > 0) {
				throw new Exception(sb.toString());
			}
		}
	}
	
	/**
	 * Builds the key for the result cache as a snapshot of the current variables.
	 * Dates are copied because they are mutable and to treat Date and Timestamp with the same time as equal.
	 * @return map of variable names and values
	 */
	public Map<String, Object> getValueKeyForCurrentVariables() {
		Map<String, Object> key = new HashMap<>();
		if (variables != null) {
			for (Map.Entry<String, Object> entry : variables.entrySet()) {
				Object value = entry.getValue();
				if (value instanceof Date) {
					value = new Date(((Date) value).getTime());
				}
				key.put(entry.getKey(), value);
			}
		}
		return key;
	}
	
	/**
	 * Evaluates the decision with the former set variables
	 * Use cached results if option cacheResults is set 
	 * @throws Exception
	 */
	public void evaluate() throws Exception {
		if (variables == null) {
			// decision without any input column, the engine does not accept null
			variables = Variables.createVariables();
		}
		Map<String, Object> inputKey = null;
		if (cacheResults) {
			inputKey = getValueKeyForCurrentVariables();
			resultset = resultCache.get(inputKey);
		}
		if (resultset == null) {
			try {
				resultset = dmnEngine.evaluateDecision(decision, variables);
				if (cacheResults) {
					resultCache.put(inputKey, resultset);
				}
			} catch (Exception e) {
				throw new Exception("Evaluating decision: " + decision.getName() + " and variables: " + variables + " failed: " + e.getMessage(), e);
			}
		}
	}
	
	/**
	 * Number result rows
	 * return count result rows
	 */
	public int countResultRows() {
		if (resultset != null) {
			return resultset.size();
		} else {
			return 0;
		}
	}
	
	/**
	 * Iterate through the result-set
	 * @return true if there is a new result record
	 * @throws Exception
	 */
	public boolean next() throws Exception {
		if (resultset == null) {
			return false;
		} else if (resultset.size() == 0) {
			if (provideOneRecordIfNoDecsionResult && provideOneRecordIfNoDecsionResultDelivered == false) {
				provideOneRecordIfNoDecsionResultDelivered = true;
				return true;
			}
		}
		if (currentResultIndex < resultset.size()) {
			oneResult = resultset.get(currentResultIndex++);
			return true;
		} else {
			return false;
		}
	}
	
	/**
	 * Returns a output value for the current result record
	 * @param outgoingSchemaColumn
	 * @return the value
	 */
	public Object getOutputValue(String outgoingSchemaColumn, boolean nullable) throws Exception {
		if (oneResult == null) {
			if (provideOneRecordIfNoDecsionResult) {
				if (nullable == false) {
					throw new Exception("For column: " + outgoingSchemaColumn + " the decision has no result and therefore provides null but column is configured as not nullable");
				}
				return null;
			} else {
				throw new IllegalStateException("We expect to have one result record but there is no one. Did you have called next and set option provideOneRecordIfNoDecsionResult correctly?");
			}
		} else {
			Object value = oneResult.get(outgoingSchemaColumn);
			if (value == null && nullable == false) {
				throw new Exception("For column: " + outgoingSchemaColumn + " null value detected but column is configured as not nullable");
			}
			return value;
		}
	}
	
	public String getOutputValueAsString(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToString(value, null);
	}
	
	public Integer getOutputValueAsInteger(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToInteger(value, null);
	}
	
	public Long getOutputValueAsLong(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToLong(value, null);
	}
	
	public Double getOutputValueAsDouble(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToDouble(value, null);
	}
	
	public Float getOutputValueAsFloat(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToFloat(value, null);
	}
	
	public BigDecimal getOutputValueAsBigDecimal(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToBigDecimal(value, null);
	}
	
	public Boolean getOutputValueAsBoolean(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToBoolean(value, null);
	}
	
	public Date getOutputValueAsDate(String outgoingSchemaColumn, boolean nullable, String pattern) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToDate(value, pattern, null);
	}

	public Short getOutputValueAsShort(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToShort(value, null);
	}

	public Byte getOutputValueAsByte(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToByte(value, null);
	}

	public Character getOutputValueAsCharacter(String outgoingSchemaColumn, boolean nullable) throws Exception {
		Object value = getOutputValue(outgoingSchemaColumn, nullable);
		return typeUtil.convertToChar(value, null);
	}

	public Object getOutputValueAsObject(String outgoingSchemaColumn, boolean nullable) throws Exception {
		return getOutputValue(outgoingSchemaColumn, nullable);
	}

	/**
	 * returns true if the string is null or empty or equals "null"
	 * @param s the string
	 * @returns true if empty 
	 */
	public static boolean isEmpty(String s) {
		if (s == null) {
			return true;
		}
		if (s.trim().isEmpty()) {
			return true;
		}
		if (s.trim().equalsIgnoreCase("null")) {
			return true;
		}
		return false;
	}

	public boolean isProvideOneRecordIfNoDecsionResult() {
		return provideOneRecordIfNoDecsionResult;
	}

	/**
	 * set true to take care we get per incoming record an outgoing record in the component
	 * @param provideOneRecordIfNoDecsionResult
	 */
	public void setProvideOneRecordIfNoDecsionResult(boolean provideOneRecordIfNoDecsionResult) {
		this.provideOneRecordIfNoDecsionResult = provideOneRecordIfNoDecsionResult;
	}

	public boolean isCacheResults() {
		return cacheResults;
	}

	public void setCacheResults(boolean cacheResults) {
		this.cacheResults = cacheResults;
	}

	public int getMaxCachedResults() {
		return maxCachedResults;
	}

	/**
	 * limits the number of cached results, the least recently used results will be removed first
	 * @param maxCachedResults
	 */
	public void setMaxCachedResults(int maxCachedResults) {
		this.maxCachedResults = maxCachedResults;
	}

	public boolean isUseCachedDecision() {
		return useCachedDecision;
	}

	/**
	 * set true to keep parsed decisions in a JVM wide cache and reuse them e.g. in iterations.
	 * Must be set before loading the decision.
	 * @param useCachedDecision
	 */
	public void setUseCachedDecision(boolean useCachedDecision) {
		this.useCachedDecision = useCachedDecision;
	}


}
