plugins {
    jacoco
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform() {}
    maxParallelForks = Runtime.getRuntime().availableProcessors()
    testLogging {
        setExceptionFormat("full")
        events("skipped", "failed")
    }

    // One object for both roles: the configuration cache gives each listener its own copy of
    // anything it shares with another one.
    val printOutputOfFailedTests = PrintOutputOfFailedTests()
    addTestOutputListener(printOutputOfFailedTests)
    addTestListener(printOutputOfFailedTests)
}

tasks.withType<JacocoReport>().configureEach {
    reports {
        xml.required = true
        xml.outputLocation = project.layout.buildDirectory.file("jacoco.xml")
        html.required = true
    }
}

class PrintOutputOfFailedTests : TestOutputListener, TestListener {
    private val outputByTest = mutableMapOf<String, StringBuilder>()

    override fun onOutput(descriptor: TestDescriptor, event: TestOutputEvent) {
        outputByTest.getOrPut(key(descriptor)) { StringBuilder() }.append(event.message)
    }

    override fun beforeSuite(suite: TestDescriptor) {}

    override fun afterSuite(suite: TestDescriptor, result: TestResult) {}

    override fun beforeTest(descriptor: TestDescriptor) {}

    override fun afterTest(descriptor: TestDescriptor, result: TestResult) {
        val output = outputByTest.remove(key(descriptor))
        if (result.resultType == TestResult.ResultType.FAILURE && !output.isNullOrEmpty()) {
            println("\n-- Output for ${descriptor.displayName} --\n$output")
        }
    }

    private fun key(descriptor: TestDescriptor) = "${descriptor.className}.${descriptor.name}"
}
