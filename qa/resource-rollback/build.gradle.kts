plugins {
    kotlin("jvm") version "2.1.21"
    application
}
repositories { mavenCentral() }
kotlin { jvmToolchain(17) }
application { mainClass.set("AuditKt") }
