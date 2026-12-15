plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
    id("org.jetbrains.changelog") version "2.5.0"
}

group = "dev.roman"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        val localIde = providers.gradleProperty("platformLocalPath")
        if (localIde.isPresent) local(localIde) else webstorm(providers.gradleProperty("platformVersion"))
        bundledPlugin("Git4Idea")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

intellijPlatform {
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            // Explicit: the default is the build of whichever platform is selected, local or downloaded.
            sinceBuild = "262"
            // Open-ended: an IDE upgrade should not disable the plugin.
            untilBuild = provider { null }
        }
    }
    // Signing and publishing read CERTIFICATE_CHAIN, PRIVATE_KEY, PRIVATE_KEY_PASSWORD and
    // PUBLISH_TOKEN from the environment.
    pluginVerification {
        ides {
            // Locally, verifierLocalPath (an installed IDE, set in ~/.gradle/gradle.properties) plus
            // the compile platform cover both ends of the range without downloads; CI checks the
            // recommended IDEs.
            val localIde = providers.gradleProperty("verifierLocalPath")
            if (localIde.isPresent) {
                current()
                local(localIde)
            } else {
                recommended()
            }
        }
    }
}

changelog {
    repositoryUrl = "https://github.com/RomanKushyk/git-ssh-accounts"
}

tasks.test {
    useJUnitPlatform()
}

tasks.runIde {
    // Manual testing without touching ~/.ssh: ./gradlew runIde -PsandboxSshDir=<dir with a config file>
    // points the plugin, and Git's own ssh, at that directory.
    providers.gradleProperty("sandboxSshDir").orNull?.let { dir ->
        val d = dir.replace('\\', '/')
        systemProperty("gitSshAccounts.sshDir", d)
        environment("GIT_SSH_COMMAND", "ssh -F \"$d/config\" -o UserKnownHostsFile=\"$d/known_hosts\"")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
}
