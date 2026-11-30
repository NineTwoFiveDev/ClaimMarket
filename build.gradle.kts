plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

/**
 * Oldest Minecraft version ClaimMarket supports. The API is compiled against it, so the jar runs on this
 * version and every newer one. Kept in step with ClaimMe.
 */
val minecraftVersion = "1.21.4"

/** Root package that every shaded dependency is relocated under, so we never clash with other plugins. */
val relocationBase = "dev.ninetwofive.claimmarket.libs"

/**
 * Maximum heap for the runServer / runFolia dev servers. Override with `-PdevServerMemory=2G`
 * or by adding `devServerMemory=2G` to ~/.gradle/gradle.properties.
 */
val devServerMemory = providers.gradleProperty("devServerMemory").getOrElse("1G")

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}

/**
 * ClaimMe's public API, copied from ClaimMe 1.1.0 into src/claimmeApi. ClaimMe is not on a Maven repository,
 * so the plugin compiles against this copy and the installed ClaimMe jar provides the classes at runtime.
 * It is never shaded into the ClaimMarket jar.
 */
val claimMeApi: SourceSet = sourceSets.create("claimmeApi")

/**
 * NineTwoFiveBanking's public API, copied from NineTwoFiveBanking 1.0.0 into src/bankingApi, the same way as
 * ClaimMe's. The installed NineTwoFiveBanking jar provides the classes at runtime; never shaded.
 */
val bankingApi: SourceSet = sourceSets.create("bankingApi")

/**
 * NineTwoFivePermissions' public API, copied from NineTwoFivePermissions 1.0.0 (api module, commit f540502) into
 * src/permissionsApi, so listing and order limits can come from its meta. The installed NineTwoFivePermissions jar
 * provides the classes at runtime; never shaded.
 */
val permissionsApi: SourceSet = sourceSets.create("permissionsApi")

dependencies {
    // Provided by the server at runtime (Paper, Purpur or Folia). Includes Adventure and MiniMessage.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")

    // Soft dependencies, present only if the server owner installs them.
    compileOnly("me.clip:placeholderapi:2.11.6")
    compileOnly(claimMeApi.output)
    "claimmeApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "claimmeApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    compileOnly(bankingApi.output)
    "bankingApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "bankingApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    compileOnly(permissionsApi.output)
    "permissionsApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "permissionsApiCompileOnly"("org.jetbrains:annotations:26.0.2")

    // Shaded and relocated into the plugin JAR.
    implementation("dev.dejvokep:boosted-yaml:1.3.7")
    implementation("com.zaxxer:HikariCP:6.3.0") {
        // Paper already ships SLF4J; bundling a second copy breaks logging bindings.
        exclude(group = "org.slf4j")
    }
    // The SQLite and MySQL JDBC drivers are bundled by Paper/Folia, so they are not shaded.

    testImplementation("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    testImplementation(claimMeApi.output)
    testImplementation(bankingApi.output)
    testImplementation(permissionsApi.output)
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.47.1.0")
    testRuntimeOnly("com.mysql:mysql-connector-j:9.1.0")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        options.release.set(21)
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial", "-parameters"))
    }

    processResources {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filteringCharset = Charsets.UTF_8.name()
        filesMatching("plugin.yml") {
            expand(props)
        }
    }

    test {
        useJUnitPlatform()
    }

    withType<Javadoc>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
    }

    jar {
        // The thin jar is never deployed; mark it so it is not confused with the shaded plugin jar.
        archiveClassifier.set("thin")
    }

    shadowJar {
        archiveClassifier.set("")
        archiveFileName.set("ClaimMarket-${project.version}.jar")
        relocate("dev.dejvokep.boostedyaml", "$relocationBase.boostedyaml")
        relocate("com.zaxxer.hikari", "$relocationBase.hikari")
        mergeServiceFiles()
        minimize {
            // HikariCP loads pool/metrics classes reflectively; keep it whole.
            exclude(dependency("com.zaxxer:HikariCP:.*"))
        }
        // BoostedYAML bundles JetBrains annotations; Paper already provides them.
        exclude("org/jetbrains/annotations/**")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/maven/**")
    }

    assemble {
        dependsOn(shadowJar)
    }

    runServer {
        minecraftVersion(minecraftVersion)
        jvmArgs("-Xms256M", "-Xmx$devServerMemory")
    }
}

// `./gradlew runFolia` boots a Folia dev server with the plugin installed, to test region threading.
runPaper.folia.registerTask {
    minecraftVersion(minecraftVersion)
    jvmArgs("-Xms256M", "-Xmx$devServerMemory")
}
