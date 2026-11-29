import sbt.*
import sbt.given
import sbt.Keys.*
import sbt.librarymanagement.LibraryManagementCodec.given
import sbt.util.CacheImplicits.given

object Sloth extends AutoPlugin {
  override def trigger = allRequirements

  object autoImport {
    val slothJar = settingKey[Option[File]]("Sloth CLI assembly used to patch pre-3.8 lazy vals before native-image")
  }
  import autoImport.*

  override def buildSettings: Seq[Setting[?]] = Seq(
    slothJar := {
      val repo = (ThisBuild / baseDirectory).value
      val checkouts = SlothLookup.checkouts(repo, SlothLookup.gitCommonDir(repo))
      val candidates = sys.env.get("SLOTH_JAR").map(file) ++
        checkouts.flatMap(c => (c / "cli" / "target" * "scala-*" / "sloth.jar").get())
      candidates.find(_.isFile)
    }
  )

  def patch(log: Logger, sloth: Option[File], entries: Seq[File], outDir: File, store: File): Seq[File] =
    sloth match {
      case None =>
        log.warn(
          "sloth: no Sloth jar found (SLOTH_JAR) — native image keeps pre-3.8 lazy vals (sun.misc.Unsafe warning)"
        )
        entries
      case Some(jar) =>
        IO.createDirectory(outDir)
        val jars = entries.filter(_.getName.endsWith(".jar"))
        val dirs = entries.filterNot(_.getName.endsWith(".jar"))
        val copies = jars.map(j => j -> outDir / j.getName)
        def sha(f: File): String = {
          val md = java.security.MessageDigest.getInstance("SHA-256")
          md.digest(IO.readBytes(f)).map(b => f"$b%02x").mkString
        }
        def marker(dst: File): File = new File(dst.getPath + ".src-sha256")
        val hashes = copies.map { case (src, _) => src -> sha(src) }.toMap
        val slothSha = sha(jar)
        val stale = copies.filter { case (src, dst) =>
          !dst.isFile || !marker(dst).isFile || IO.read(marker(dst)).trim != hashes(src)
        }
        def stored(src: File): File = store / s"${hashes(src).take(32)}-${slothSha.take(16)}" / src.getName
        val (own, others) = stale.partition { case (src, _) => src.getName.startsWith("histmersion-") }
        val (reused, toPatch) = others.partition { case (src, _) => stored(src).isFile }
        stale.foreach { case (src, dst) => IO.delete(marker(dst)) }
        own.foreach { case (src, dst) => IO.copyFile(src, dst) }
        reused.foreach { case (src, dst) => IO.copyFile(stored(src), dst) }
        toPatch.foreach { case (src, dst) => IO.copyFile(src, dst) }
        val hierarchy = (copies.map(_._2) ++ dirs).mkString(java.io.File.pathSeparator)
        val originals = (jars ++ dirs).mkString(java.io.File.pathSeparator)
        val javaBin = sys.env.get("JAVA_HOME").map(_ + "/bin/java").getOrElse("java")
        val par = math.max(1, math.min(8, java.lang.Runtime.getRuntime.availableProcessors / 2))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(par)
        val runs = try {
          val fs = toPatch.map { case (_, dst) =>
            pool.submit(new java.util.concurrent.Callable[(File, Int)] {
              def call(): (File, Int) = dst -> scala.sys.process
                .Process(
                  Seq(javaBin, "-jar", jar.getAbsolutePath, dst.getAbsolutePath, "--hierarchy-classpath", originals)
                )
                .!(scala.sys.process.ProcessLogger(_ => (), e => if e.contains("Error") then log.error(s"sloth: $e")))
            })
          }
          fs.map(_.get())
        } finally pool.shutdown()
        runs.collectFirst { case (dst, rc) if rc != 0 => sys.error(s"sloth failed on ${dst.getName} (exit $rc)") }
        if toPatch.nonEmpty then {
          val verifier = (file("scripts") / "bundle" / "SlothVerify.java").getAbsolutePath
          val pairs = toPatch.flatMap { case (src, dst) => Seq(src.getAbsolutePath, dst.getAbsolutePath) }
          val out = new StringBuilder
          val rc = scala.sys.process
            .Process(Seq(javaBin, verifier, hierarchy) ++ pairs)
            .!(scala.sys.process.ProcessLogger(l => out.append(l).append('\n'), e => out.append(e).append('\n')))
          out.toString.linesIterator.filter(_.nonEmpty).foreach(l => log.warn(s"sloth verify: $l"))
          if rc != 0 then sys.error("sloth verify: a class stays unverifiable after restoring its original bytes")
        }
        toPatch.foreach { case (src, dst) =>
          val keep = stored(src)
          val tmp = new File(keep.getPath + s".tmp-${java.util.UUID.randomUUID()}")
          IO.copyFile(dst, tmp)
          java.nio.file.Files.move(
            tmp.toPath,
            keep.toPath,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING
          )
        }
        stale.foreach { case (src, dst) => IO.write(marker(dst), hashes(src)) }
        log.info(
          s"sloth: ${toPatch.size} jar(s) patched and verified ($par at a time), ${reused.size} reused, " +
            s"${own.size} of ours copied, ${copies.size - stale.size} up to date → $outDir"
        )
        copies.map(_._2) ++ dirs
    }

}
