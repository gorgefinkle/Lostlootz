plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

group = "net.chestloot"
version = "3.0.6"

repositories { mavenCentral() }

dependencies {
    paperweight.paperDevBundle("26.2.build.129-stable")
    compileOnly("org.yaml:snakeyaml:2.6")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.compileJava {
    options.release.set(25)
    options.encoding = "UTF-8"
}

tasks.jar {
    archiveFileName.set("LOSTLootz-Paper26.2.jar")
}
