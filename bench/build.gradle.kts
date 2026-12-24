import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
plugins { id("org.jetbrains.kotlin.multiplatform") version "2.4.21" }
val kernel = System.getenv("KERNEL")
kotlin {
  fun KotlinNativeTarget.bench() {
    compilations.getByName("main").cinterops.create("dm") {
      definitionFile.set(file("dm.def")); includeDirs("$kernel/include")
      extraOpts("-libraryPath","$kernel/target/release","-staticLibrary","libdittomesh.a")
    }
    binaries.executable { entryPoint="main" }
  }
  if (System.getProperty("os.name").startsWith("Mac")) macosArm64 { bench() } else linuxX64 { bench() }
  sourceSets { val target = if (System.getProperty("os.name").startsWith("Mac")) "macosArm64Main" else "linuxX64Main"
    getByName(target) { kotlin.srcDir("src/main"); dependencies { implementation("com.isycat:ditto3d-renderer:0.1.0-SNAPSHOT") } } }
}
