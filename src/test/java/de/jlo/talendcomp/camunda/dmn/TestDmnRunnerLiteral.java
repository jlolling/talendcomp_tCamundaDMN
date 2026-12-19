package de.jlo.talendcomp.camunda.dmn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.time.Instant;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Decisions with a literal expression and the cache for parsed decisions
 */
public class TestDmnRunnerLiteral {

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private void write(File file, String expression, String typeRef) throws Exception {
		Files.writeString(file.toPath(), "<definitions xmlns='https://www.omg.org/spec/DMN/20191111/MODEL/' id='d' name='d' namespace='n'>"
				+ "<decision id='k' name='k'><variable id='v' name='out'" + (typeRef != null ? " typeRef='" + typeRef + "'" : "") + "/>"
				+ "<literalExpression id='l'><text>" + expression + "</text></literalExpression></decision></definitions>");
	}

	private DmnRunner load(String expression, String typeRef) throws Exception {
		File file = folder.newFile();
		write(file, expression, typeRef);
		DmnRunner runner = new DmnRunner();
		runner.loadDmnFromFile("k", file.getAbsolutePath());
		return runner;
	}

	@Test
	public void testFeelDates() throws Exception {
		SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm");
		for (String typeRef : new String[] {null, "date"}) {
			// no input values: the decision must be evaluated anyway
			DmnRunner runner = load("date(\"2024-12-25\")", typeRef);
			runner.evaluate();
			assertTrue(runner.next());
			assertEquals("2024-12-25 00:00", sdf.format(runner.getOutputValueAsDate("out", false, "yyyy-MM-dd")));
			runner = load("date and time(\"2024-12-25T10:15:00\")", typeRef);
			runner.evaluate();
			assertTrue(runner.next());
			assertEquals("2024-12-25 10:15", sdf.format(runner.getOutputValueAsDate("out", false, "yyyy-MM-dd")));
		}
	}

	@Test
	public void testDateTextWithTimeZone() throws Exception {
		for (String typeRef : new String[] {null, "string", "date"}) {
			DmnRunner runner = load("\"2024-12-25T15:15:30+05:00\"", typeRef);
			runner.evaluate();
			assertTrue(runner.next());
			assertEquals(Instant.parse("2024-12-25T10:15:30Z"), runner.getOutputValueAsDate("out", false, "yyyy-MM-dd").toInstant());
		}
	}

	@Test
	public void testValidateOutput() throws Exception {
		DmnRunner runner = load("1", null);
		runner.addExpectedOutputVariable("out");
		runner.validateOutputVariables();
		runner.addExpectedOutputVariable("outt");
		assertThrows(Exception.class, runner::validateOutputVariables);
	}

	@Test
	public void testCachedDecisionDetectsChangedFile() throws Exception {
		File file = folder.newFile();
		write(file, "1", null);
		assertEquals(Integer.valueOf(1), evaluateCached(file));
		assertEquals(Integer.valueOf(1), evaluateCached(file));
		write(file, "234", null);
		assertEquals(Integer.valueOf(234), evaluateCached(file));
	}

	private Integer evaluateCached(File file) throws Exception {
		DmnRunner runner = new DmnRunner();
		runner.setUseCachedDecision(true);
		runner.loadDmnFromFile("k", file.getAbsolutePath());
		runner.evaluate();
		assertTrue(runner.next());
		return runner.getOutputValueAsInteger("out", false);
	}

}
