configurations.configureEach {
    val configuration = name
    dependencies.withType<ProjectDependency>().configureEach {
        refusedDependency(project.path, configuration, path)?.let { throw GradleException(it) }
    }
}
