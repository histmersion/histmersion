addSbtPlugin("com.kubuszok" % "sbt-kubuszok" % "0.2.7")

addRemoteCachePlugin

libraryDependencies += ("org.scala-js" %% "scalajs-env-jsdom-nodejs" % "1.1.1")
  .cross(CrossVersion.for3Use2_13)
  .exclude("org.scala-js", "scalajs-js-envs_2.13")
  .exclude("org.scala-js", "scalajs-env-nodejs_2.13")

Compile / unmanagedSourceDirectories := Seq(baseDirectory.value / "enforcement")

Global / localCacheDirectory := appConfiguration.value.baseDirectory.getCanonicalFile / "target" / "sbt-cache"
