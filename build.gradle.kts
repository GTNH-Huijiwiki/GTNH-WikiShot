
plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

val stableJavaCompiler = javaToolchains.compilerFor {
    languageVersion = JavaLanguageVersion.of(25)
}

tasks.named<JavaCompile>("compileJava") {
    javaCompiler = stableJavaCompiler
}

tasks.test {
    useJUnitPlatform()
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

// ImageFileWriter instantiates WebPImageWriterSpi / WebPImageReaderSpi directly. Stripping their META-INF/services
// entries stops Java 8's IIORegistry from loading classfile major 53 classes during PNG ImageIO initialization.
tasks.named<org.gradle.api.tasks.bundling.Jar>("shadowJar") {
    exclude("META-INF/services/javax.imageio.spi.*")
}
