
plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

val stableJavaCompiler = javaToolchains.compilerFor {
    languageVersion = JavaLanguageVersion.of(25)
}

tasks.named<JavaCompile>("compileJava") {
    javaCompiler = stableJavaCompiler
}

// The generated Tags source is a single plain Java class. The bundled Azul Java 17 javac fails while closing the
// --release 8 ct.sym archive. Java 25 is stable here; UTF-8 must be selected before its argument file is expanded,
// because this checkout contains Chinese path characters.
tasks.named<JavaCompile>("compileInjectedTagsJava") {
    javaCompiler = stableJavaCompiler
    options.isFork = true
    options.forkOptions.executable = stableJavaCompiler.get().executablePath.asFile.absolutePath
    options.forkOptions.jvmArgs = listOf("-J-Dfile.encoding=UTF-8")
}
