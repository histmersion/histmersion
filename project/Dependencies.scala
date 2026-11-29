import sbt.*

object Dependencies {
  object V {
    val scala = "3.10.1"
    val scalafix = "0.14.9"
    val scalafixScala = "2.13.18"
    val tapir = "1.14.1"
    val sttp = "4.1.3" // sttp client4 (CLI → server HTTP client); what tapir 1.14.1 is built with
    // io.netty — tapir-netty-server-sync brings netty-all 4.2.19; overridden build-wide to the newest 4.2 patch for its
    // security fixes (4.2.20: two out-of-bounds reads in netty-buffer, among others). Drop when tapir brings it.
    val netty = "4.2.21.Final"
    val chimp = "0.6.0"
    val jsoniter =
      "2.43.0"
    val kindlings =
      "0.4.0"
    val hearth =
      "0.4.5"
    val scallop =
      "6.0.1"
    val ox = "1.0.2"
    val magnum = "2.0.0"
    val postgres = "42.7.14"
    val hikari = "7.1.0"
    val flyway = "13.12.2"
    val snakeyaml = "2.7"
    val sconfig = "2.1.0"
    val flexmark = "0.64.8"
    val scribe = "3.19.1"
    val laminar = "17.2.1"
    val sttpAi = "0.12.0"
    val chimney = "2.1.1"
    val iron = "3.4.1"
    val munit = "1.3.6"
    val apispec = "0.12.0"
    val coursierInterface = "1.0.30"
    val scalaJavaTime = "2.11.0"
  }

  object BuildVersions {
    val FileName = "build-versions.properties"

    val entries: List[(String, String)] =
      List("scala" -> V.scala, "scalafix" -> V.scalafix, "scalafixScala" -> V.scalafixScala, "munit" -> V.munit)

    val text: String = entries.map { case (k, v) => s"$k=$v\n" }.mkString

    def write(out: File): File = {
      if !out.isFile || IO.read(out) != text then {
        IO.createDirectory(out.getParentFile)
        val tmp = java.nio.file.Files.createTempFile(out.getParentFile.toPath, out.getName, ".tmp")
        IO.write(tmp.toFile, text)
        val _ = java.nio.file.Files.move(
          tmp,
          out.toPath,
          java.nio.file.StandardCopyOption.REPLACE_EXISTING,
          java.nio.file.StandardCopyOption.ATOMIC_MOVE
        )
      }
      out
    }

    def sdkmanrc(base: File, key: String): Option[String] = {
      val f = base / ".sdkmanrc"
      if !f.isFile then None
      else IO.readLines(f).map(_.trim).collectFirst { case l if l.startsWith(key + "=") => l.stripPrefix(key + "=") }
    }
  }
}
