// Init script that downloads what the Gradle tasks of the workflows resolve at run time but a unit test run does not: the other configurations of every project (the JaCoCo
// report's Ant tasks, the lint and detekt tools). qualidade.yml runs it in the job that fills the Gradle cache that all the other jobs restore:
//   ./gradlew --init-script scripts/dev/resolve-dependencies.init.gradle.kts reauResolveDependencies
// A configuration that cannot be resolved by itself (no attributes to choose a variant: that is how Gradle says it is not meant to be) is skipped with a line in the log;
// one that fails for a download (a status code, a timeout, a dropped connection) fails the task, with the text of the failure, so that scripts/dev/gradle_retry.py repeats it
// and no cache is saved with a hole in it.
allprojects {
    tasks.register("reauResolveDependencies") {
        notCompatibleWithConfigurationCache("resolves the configurations while it runs")
        doLast {
            val download = Regex("Could not (?:GET|HEAD|POST|download|get resource)|Received status code|timed out|Connection (?:reset|refused)|UnknownHost|Remote host terminated")
            var resolved = 0
            val failed = mutableListOf<String>()
            configurations.toList().filter { it.isCanBeResolved }.forEach { configuration ->
                try {
                    configuration.resolve()
                    resolved++
                } catch (e: Exception) {
                    var text = ""
                    var cause: Throwable? = e
                    while (cause != null) {
                        text += cause.message.orEmpty() + "\n"
                        cause = cause.cause
                    }
                    if (download.containsMatchIn(text)) {
                        failed += "${configuration.name}: $text"
                    } else {
                        println("Skipped ${project.path}:${configuration.name}: ${e.message?.lineSequence()?.firstOrNull()}")
                    }
                }
            }
            println("${project.path}: $resolved configurations resolved, ${failed.size} failed")
            if (failed.isNotEmpty()) throw GradleException("A download failed while resolving the configurations:\n" + failed.joinToString("\n"))
        }
    }
}
