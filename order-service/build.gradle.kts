plugins { alias(libs.plugins.spring.boot) }

dependencies {
    implementation(project(":common"))
    testImplementation(testFixtures(project(":common")))
}

tasks.jar { enabled = false }
