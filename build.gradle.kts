import org.gradle.api.tasks.wrapper.Wrapper

plugins {
    id("com.android.application") version "9.4.1" apply false
}

tasks.named<Wrapper>("wrapper") {
    gradleVersion = "9.8.1"
    distributionType = Wrapper.DistributionType.BIN
    distributionSha256Sum = "dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f"
}
