import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":feature:entry:domain"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit4)
}

tasks.test {
    useJUnit()
    systemProperty("fixture.repositoryRoot", rootProject.projectDir.absolutePath)
}

fun Test.configureFocusedFixtureTest(testClass: String) {
    group = "verification"
    dependsOn("testClasses")
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnit()
    filter {
        includeTestsMatching(testClass)
    }
    systemProperty("fixture.repositoryRoot", rootProject.projectDir.absolutePath)
}

tasks.register<Test>("fixtureLifecycleTest") {
    configureFocusedFixtureTest("org.mercurio.client.fixture.DeterministicGatewayFixtureTest")
}

tasks.register<Test>("fixtureContractTest") {
    configureFocusedFixtureTest("org.mercurio.client.fixture.contract.ContractFixtureParserTest")
    filter {
        includeTestsMatching("org.mercurio.client.fixture.contract.ProfileAndDashboardContractFixtureTest")
    }
}

tasks.register<Test>("journeyScenarioTest") {
    configureFocusedFixtureTest("org.mercurio.client.fixture.journey.JourneyScenarioTest")
    inputs.dir(rootProject.file("fixtures/mercurio/journey"))
        .withPropertyName("journeyFixtures")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.file("fixtures/mercurio/journey-tls"))
        .withPropertyName("journeyTls")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(rootProject.file("fixtures/mercurio/pinned-fixture.properties"))
        .withPropertyName("pinnedDescriptor")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.register<JavaExec>("runJourneyGateway") {
    group = "verification"
    description = "Starts one deterministic journey Gateway from an explicit repository-owned scenario."
    val scenarioName = providers.gradleProperty("scenario").orElse("")
    val keystorePath = providers.gradleProperty("journeyKeystore")
    val keystorePassword = providers.gradleProperty("journeyKeystorePassword")
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.mercurio.client.fixture.journey.JourneyGatewayMainKt")
    systemProperty("fixture.repositoryRoot", rootProject.projectDir.absolutePath)
    args(rootProject.file("fixtures/mercurio/journey/scenarios/${scenarioName.get()}.json").absolutePath)
    keystorePath.orNull?.let { args(it) }
    keystorePassword.orNull?.let { args(it) }
}

tasks.register<JavaExec>("runJourneyVerifier") {
    group = "verification"
    description = "Asserts repository-owned gateway invariants for one completed journey."
    val telemetryUrl = providers.gradleProperty("telemetryUrl")
    val scenarioName = providers.gradleProperty("scenario")
    val keystorePath =
        providers.gradleProperty("journeyKeystore")
            .orElse(rootProject.file("fixtures/mercurio/journey-tls/journey-gateway.p12").absolutePath)
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.mercurio.client.fixture.journey.JourneyVerifierKt")
    doFirst {
        args(telemetryUrl.get(), scenarioName.get(), keystorePath.get())
    }
}

tasks.register("journeyGatewayClasspath") {
    group = "verification"
    description = "Writes the journey Gateway runtime classpath so CI can launch the JVM directly."
    dependsOn("classes")
    doLast {
        val classpathFile = File(layout.buildDirectory.get().asFile, "journey-classpath.txt")
        classpathFile.parentFile.mkdirs()
        classpathFile.writeText(sourceSets["main"].runtimeClasspath.asPath)
    }
}
