import com.vanniktech.maven.publish.JavaPlatform

plugins {
    `java-platform`
    alias(libs.plugins.mavenPublish)
}

// Exactly C7's libraries, each at its own version and nothing third-party;
// verify-publication.sh fails on drift.
dependencies {
    constraints {
        api(project(":anysdui-annotations"))
        api(project(":anysdui-protocol"))
        api(project(":anysdui-runtime"))
        api(project(":anysdui-processor"))
        api(project(":anysdui-compose-foundation"))
        api(project(":anysdui-compose-material"))
        api(project(":anysdui-compose-material3"))
        api(project(":anysdui-compose-3d"))
        api(project(":anysdui-compose-basic"))
        api(project(":anysdui-compose-charts"))
        api(project(":anysdui-compose-cupertino"))
        api(project(":anysdui-compose-markdown"))
        api(project(":anysdui-compose-mcp"))
        api(project(":anysdui-compose-media"))
        api(project(":anysdui-compose-testing"))
        api(project(":anysdui-compose-xr"))
        api(project(":anysdui-a2a"))
        api(project(":anysdui-agent"))
        api(project(":anysdui-transport-ktor"))
        api(project(":anysdui-validation"))
    }
}

mavenPublishing {
    configure(JavaPlatform())
    // Central-ready only: registers the Portal target; nothing in this repo invokes it (#195).
    publishToMavenCentral()
}
