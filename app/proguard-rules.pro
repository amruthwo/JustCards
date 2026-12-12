
# Ktor checks for an attached IntelliJ debugger through java.lang.management, which Android lacks.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
