package de.jlo.talendcomp.camunda.dmn;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import org.junit.Test;
import org.talend.core.model.metadata.IMetadataColumn;
import org.talend.core.model.metadata.types.JavaTypesManager;

import de.jlo.talendcomp.javajet.JavaSourceCompiler;
import de.jlo.talendcomp.javajet.JetComponent;
import de.jlo.talendcomp.javajet.mock.FakeConnection;
import de.jlo.talendcomp.javajet.mock.FakeMetadataTable;
import de.jlo.talendcomp.javajet.mock.FakeNode;
import de.jlo.talendcomp.javajet.mock.FakeProcess;

/**
 * Generates the job code from the templates, compiles it and runs it with collect_sum_example.dmn.
 * row1 --&gt; tCamundaDMN_1 --&gt; row2
 */
public class TestTemplatesGenerated {

	private static String struct(String name, FakeMetadataTable schema) {
		StringBuilder sb = new StringBuilder("public static class " + name + "Struct {\n");
		for (IMetadataColumn col : schema.getListColumns()) {
			sb.append("public ").append(JavaTypesManager.getTypeToGenerate(col.getTalendType(), col.isNullable()))
					.append(" ").append(col.getLabel()).append(";\n");
		}
		return sb.append("}\n").toString();
	}

	/**
	 * Compiles the job for the given type of the output column surcharge
	 */
	private static BiFunction<Object[], Map<String, Object>, List<Object[]>> createJob(String outputType, boolean nullable) throws Exception {
		return createJob(outputType, nullable, "RESOURCE", "/collect_sum_example.dmn", "surcharge");
	}

	@SuppressWarnings("unchecked")
	private static BiFunction<Object[], Map<String, Object>, List<Object[]>> createJob(String outputType, boolean nullable, String dmnSource, String path, String decisionKey) throws Exception {
		JetComponent component = JetComponent.load(Paths.get("src/main/components/tCamundaDMN"));
		FakeMetadataTable input = new FakeMetadataTable("input")
				.addColumn("product", "id_String", true)
				.addColumn("type", "id_String", true)
				.addColumn("grade", "id_String", true)
				.addColumn("width", "id_Integer", true);
		FakeMetadataTable output = input.copy("tCamundaDMN_1").addColumn("surcharge", outputType, nullable);
		FakeProcess process = new FakeProcess("dmn_job");
		FakeNode source = process.addNode(new FakeNode("tFixedFlowInput_1", "tFixedFlowInput")).setSchema(input);
		FakeNode node = process.addNode(component.createNode("tCamundaDMN_1"));
		node.setSchema(output);
		node.setParam("DMN_SOURCE", dmnSource);
		node.setParam("RESOURCE".equals(dmnSource) ? "RESOURCE_NAME" : "FILE_PATH", "\"" + path + "\"");
		node.setParam("DECISION_KEY", "\"" + decisionKey + "\"");
		node.setSchemaTableValue("COLUMN_CONFIG", "surcharge", "USE_AS_OUTPUT", "true");
		FakeNode target = process.addNode(new FakeNode("tLogRow_1", "tLogRow")).setSchema(output.copy("tLogRow_1"));
		FakeConnection.connect(source, node, "row1");
		FakeConnection.connect(node, target, "row2");
		String className = "DmnJob" + System.nanoTime();
		String src = "package jobgen;\nimport java.math.BigDecimal;\n" // Studio adds this import too
				+ "public class " + className + " implements java.util.function.BiFunction<Object[], java.util.Map<String, Object>, java.util.List<Object[]>> {\n"
				+ struct("row1", input) + struct("row2", output)
				+ "public java.util.List<Object[]> apply(Object[] v, java.util.Map<String, Object> globalMap) {\n"
				+ "try { return run(v, globalMap); } catch (Exception e) { throw new RuntimeException(e); }\n}\n"
				+ "private java.util.List<Object[]> run(Object[] v, java.util.Map<String, Object> globalMap) throws Exception {\n"
				+ "java.util.List<Object[]> result = new java.util.ArrayList<>();\n"
				+ "row1Struct row1 = new row1Struct(); row2Struct row2 = new row2Struct();\n"
				+ "row1.product = (String) v[0]; row1.type = (String) v[1]; row1.grade = (String) v[2]; row1.width = (Integer) v[3];\n"
				+ component.generate(JetComponent.BEGIN, node) + "\n"
				+ component.generate(JetComponent.MAIN, node) + "\n"
				+ "result.add(new Object[] {row2.product, row2.surcharge});\n"
				+ "}\n" // closes the loop of the main part, Studio does this because of IS_MULTIPLYING_OUTPUTS
				+ component.generate(JetComponent.END, node) + "\n"
				+ "return result;\n}\n}\n";
		return (BiFunction<Object[], Map<String, Object>, List<Object[]>>) new JavaSourceCompiler()
				.compile("jobgen." + className, src).getDeclaredConstructor().newInstance();
	}

	@Test
	public void testRunJob() throws Exception {
		Map<String, Object> globalMap = new HashMap<>();
		List<Object[]> rows = createJob("id_Integer", true).apply(new Object[] {"Product1", "1", "4307", 2000}, globalMap);
		assertEquals(2, rows.size());
		assertArrayEquals(new Object[] {"Product1", 10}, rows.get(0));
		assertArrayEquals(new Object[] {"Product1", 250}, rows.get(1));
		assertEquals(2, globalMap.get("tCamundaDMN_1_NB_LINE"));
	}

	private static void assertLoadFails(String source, String path, String decisionKey, String expectedMessage) throws Exception {
		Map<String, Object> globalMap = new HashMap<>();
		BiFunction<Object[], Map<String, Object>, List<Object[]>> job = createJob("id_Integer", true, source, path, decisionKey);
		assertThrows(RuntimeException.class, () -> job.apply(new Object[] {"Product1", "1", "4307", 2000}, globalMap));
		String message = (String) globalMap.get("tCamundaDMN_1_ERROR_MESSAGE");
		assertTrue("ERROR_MESSAGE: " + message, message != null && message.contains(expectedMessage));
	}

	@Test
	public void testErrorMessageIfLoadFails() throws Exception {
		assertLoadFails("FILE", "/not/existing.dmn", "surcharge", "does not exist or cannot be read");
		assertLoadFails("RESOURCE", "/not_existing.dmn", "surcharge", "not available");
		assertLoadFails("RESOURCE", "/collect_sum_example.dmn", "wrong_key", "Unable to find decision with id 'wrong_key'");
	}

	@Test
	public void testOutputTypesCompile() throws Exception {
		List<String> errors = new ArrayList<>();
		for (String type : new String[] {"String", "Integer", "Long", "Short", "Byte", "Double", "Float", "BigDecimal", "Boolean", "Date", "Character", "Object"}) {
			for (boolean nullable : new boolean[] {true, false}) {
				try {
					createJob("id_" + type, nullable);
				} catch (Exception e) {
					errors.add(type + " nullable=" + nullable + ": " + e.getMessage());
				}
			}
		}
		assertEquals("", String.join("\n", errors));
	}

}
