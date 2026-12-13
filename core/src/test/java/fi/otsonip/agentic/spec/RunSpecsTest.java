package fi.otsonip.agentic.spec;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Runs every Gherkin feature in {@code spec/features} against the real core classes.
 *
 * <p>The feature files are copied onto the test classpath by the resources plugin, so there is
 * exactly one copy of each specification and it lives next to the TLA+ model — not in a test tree
 * that drifts from the documentation.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features")
@ConfigurationParameter(key = "cucumber.glue", value = "fi.otsonip.agentic.spec")
@ConfigurationParameter(key = "cucumber.plugin", value = "pretty")
public class RunSpecsTest {
}
