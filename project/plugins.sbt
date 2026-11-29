addSbtPlugin("com.kubuszok" % "sbt-kubuszok" % "0.2.6")

Global / localCacheDirectory := appConfiguration.value.baseDirectory.getCanonicalFile / "target" / "sbt-cache"
