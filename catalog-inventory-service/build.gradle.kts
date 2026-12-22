plugins { alias(libs.plugins.spring.boot) }

dependencies {
    implementation(project(":common"))
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    testImplementation(testFixtures(project(":common")))
}

tasks.jar { enabled = false }
