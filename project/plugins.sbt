// NOTE: sbt-native-image (and most native-image plugins) are not yet published for sbt 2.0
// (plugins there are Scala-3 `_sbt2_3` artifacts). Native images are built by a small custom
// `nativeImage` task (project/NativeImage.scala) that shells out to GraalVM's `native-image` directly.

addSbtPlugin("com.kubuszok" % "sbt-kubuszok" % "0.2.6")

Global / localCacheDirectory := appConfiguration.value.baseDirectory.getCanonicalFile / "target" / "sbt-cache"
