val stainlessVersion = "0.11.2"
val forkScala = "3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY"
val productScala = "3.10.2-RC2"

val sharedSources = settingKey[Seq[File]]("the verified part's source directories")

ThisBuild / sharedSources := Seq((ThisBuild / baseDirectory).value / "kernel-verified" / "src" / "main" / "scala")

val StainlessSources = config("stainless-sources").hide

val excludedLibraryDirectories = Set("io", "util")
val qualifiedTypeAlias = "type UInt31 = {v: BigInt with 0 <= v && v <= IntMaxValue}"

lazy val stainlessLibrary = project
  .in(file("stainless-library"))
  .settings(
    scalaVersion := productScala,
    ivyConfigurations += StainlessSources,
    libraryDependencies += ("ch.epfl.lara" %% "stainless-library" % stainlessVersion % StainlessSources)
      .classifier("sources")
      .intransitive(),
    Compile / sourceGenerators += Def.task {
      val jars = update.value.select(configurationFilter(StainlessSources.name))
      val out = (Compile / sourceManaged).value / "stainless"
      IO.delete(out)
      val unpacked = jars.flatMap(jar => IO.unzip(jar, out, (name: String) => name.endsWith(".scala"))).toSeq
      val kept = unpacked.filterNot(f => excludedLibraryDirectories.exists(d => f.toPath.startsWith((out / d).toPath)))
      unpacked.filterNot(kept.contains).foreach(IO.delete)
      kept.foreach { f =>
        val text = IO.read(f)
        if text.contains(qualifiedTypeAlias) then IO.write(f, text.replace(qualifiedTypeAlias, ""))
      }
      kept: Seq[File]
    }.taskValue
  )

lazy val kernelVerified = project
  .in(file("kernel-verified"))
  .dependsOn(stainlessLibrary)
  .settings(
    scalaVersion := productScala,
    scalacOptions ++= Seq(
      "-source:future",
      "-deprecation",
      "-feature",
      "-unchecked",
      "-language:strictEquality",
      "-Werror",
      "-Wall",
      "-Wunused:all",
      "-Wvalue-discard",
      "-Wnonunit-statement",
      "-Wsafe-init",
      "-Yexplicit-nulls",
      "-language:experimental.captureChecking"
    )
  )

lazy val kernelVerifiedCheck = project
  .in(file("kernel-verified-check"))
  .settings(
    scalaOrganization := "ch.epfl.lara",
    scalaVersion := forkScala,
    Compile / unmanagedSourceDirectories := (ThisBuild / sharedSources).value,
    libraryDependencies += "ch.epfl.lara" %% "stainless-library" % stainlessVersion,
    libraryDependencies += compilerPlugin("ch.epfl.lara" % s"stainless-dotty-plugin_$forkScala" % stainlessVersion),
    scalacOptions ++= Seq("-Werror")
  )

lazy val timeoutCanaryCheck = project
  .in(file("timeout-canary-check"))
  .settings(
    scalaOrganization := "ch.epfl.lara",
    scalaVersion := forkScala,
    Compile / unmanagedSourceDirectories := Seq((ThisBuild / baseDirectory).value / "canaries"),
    Compile / unmanagedSources / includeFilter := "Timeout.scala",
    libraryDependencies += "ch.epfl.lara" %% "stainless-library" % stainlessVersion,
    libraryDependencies += compilerPlugin("ch.epfl.lara" % s"stainless-dotty-plugin_$forkScala" % stainlessVersion),
    scalacOptions ++= Seq("-Werror")
  )

lazy val verifiedHello = project
  .in(file("verified-hello"))
  .dependsOn(kernelVerified)
  .settings(scalaVersion := productScala, scalacOptions += "-language:experimental.captureChecking")

lazy val lawSuites = project
  .in(file("law-suites"))
  .dependsOn(kernelVerified)
  .settings(
    scalaVersion := productScala,
    libraryDependencies += "org.scalameta" %% "munit-scalacheck" % "1.2.0" % Test
  )
