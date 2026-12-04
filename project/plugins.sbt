addSbtPlugin("com.kubuszok" % "sbt-kubuszok" % "0.2.6")

Compile / unmanagedSourceDirectories := Seq(baseDirectory.value / "enforcement")

Global / localCacheDirectory := appConfiguration.value.baseDirectory.getCanonicalFile / "target" / "sbt-cache"
