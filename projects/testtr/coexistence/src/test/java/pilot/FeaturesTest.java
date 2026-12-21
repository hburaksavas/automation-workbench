package pilot;

import org.junit.platform.suite.api.*;

@Suite
@IncludeEngines("cucumber")
@SelectPackages("features")
@ConfigurationParameter(key="cucumber.glue", value="pilot")
public class FeaturesTest {}
