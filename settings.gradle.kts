rootProject.name = "maksflower"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

include("common", "api-gateway", "catalog-inventory-service", "order-service", "payment-service", "ai-florist-service")
