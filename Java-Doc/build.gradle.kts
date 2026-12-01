import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.dokka.gradle.engine.parameters.VisibilityModifier

plugins {
    id("org.jetbrains.dokka")
}

repositories { mavenCentral() }

dependencies {
    dokka(project(":"))
}

// 映射器以 internal 类型组织规则，源码手册需要收录这些实现入口。
rootProject.extensions.configure<DokkaExtension> {
    dokkaSourceSets.configureEach {
        documentedVisibilities.add(VisibilityModifier.Internal)
    }
}

dokka {
    moduleName.set(rootProject.name)
    dokkaPublications.named("html") {
        outputDirectory.set(layout.projectDirectory.dir("pages/snapshot"))
    }
}
