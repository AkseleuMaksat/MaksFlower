plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spotless)
}

repositories { mavenCentral() }

spotless {
    java {
        target("*/src/**/*.java")
        palantirJavaFormat("2.80.0")
        removeUnusedImports()
    }
}

subprojects {
    apply(plugin = "java-library")

    group = "kz.maksflower"
    version = "1.0.0"

    extensions.configure<JavaPluginExtension> {
        toolchain { languageVersion = JavaLanguageVersion.of(21) }
    }

    val catalog = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")
    dependencies {
        listOf("spring-boot-bom", "spring-cloud-bom", "testcontainers-bom").forEach {
            add("implementation", platform(catalog.findLibrary(it).get()))
        }
        add("testImplementation", "org.springframework.boot:spring-boot-starter-test")
        add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.add("-parameters")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        maxHeapSize = "768m"
        testLogging { events("failed", "skipped") }
    }
}
