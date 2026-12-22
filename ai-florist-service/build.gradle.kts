plugins { alias(libs.plugins.spring.boot) }

dependencies {
    implementation(project(":common"))
    implementation(platform(libs.spring.ai.bom))
    implementation("org.springframework.ai:spring-ai-starter-model-openai")
    implementation("org.springframework.ai:spring-ai-starter-model-ollama")
    implementation("org.springframework.ai:spring-ai-starter-vector-store-pgvector")
    implementation("org.springframework.ai:spring-ai-model-chat-memory-repository-jdbc")
    implementation(libs.resilience4j.spring.boot3)
    testImplementation(testFixtures(project(":common")))
}

tasks.jar { enabled = false }

// Документы лежат в docs/, чтобы их было удобно читать и править; в jar попадает копия
tasks.processResources {
    from(rootProject.layout.projectDirectory.dir("docs/knowledge-base")) { into("knowledge-base") }
    from(rootProject.layout.projectDirectory.file("docs/eval-results/eval-summary.json"))
}

// Evals — отдельный набор: он измеряет качество ответов и с настоящей моделью идёт минуты
val evalTest by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output + sourceSets.test.get().output
    runtimeClasspath += sourceSets.main.get().output + sourceSets.test.get().output
}
configurations[evalTest.implementationConfigurationName].extendsFrom(configurations.testImplementation.get())
configurations[evalTest.runtimeOnlyConfigurationName].extendsFrom(configurations.testRuntimeOnly.get())

tasks.register<Test>("evalTest") {
    group = "verification"
    description = "Качество AI-флориста: AI_PROVIDER=mock|ollama|openai, отчёт в docs/eval-report.md"
    testClassesDirs = evalTest.output.classesDirs
    classpath = evalTest.runtimeClasspath
    systemProperty("eval.docs", rootProject.layout.projectDirectory.dir("docs").asFile.path)
    outputs.upToDateWhen { false }
}
