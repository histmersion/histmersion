package histmersion.enforcement

import sbt.*
import sbt.Keys.*

import java.io.File
import java.security.MessageDigest
import java.util.jar.JarFile
import scala.sys.process.{Process, ProcessLogger}
import scala.util.Using

object RelinkKit {
  val relinkKit = taskKey[File]("Assemble the portable server relink kit without linking an image")
  val patchedClasspath = taskKey[Seq[File]]("Ordered, verified Sloth-patched Runtime jars")
  val slothJar = taskKey[File]("Sloth assembly supplied through SLOTH_JAR")

  private def sha(file: File): String =
    MessageDigest.getInstance("SHA-256").digest(IO.readBytes(file)).map(byte => f"${byte & 0xff}%02x").mkString

  private def checkedNames(files: Seq[File]): Seq[String] = {
    val names = files.map(_.getName)
    if files.exists(file => !file.isFile || !file.getName.endsWith(".jar")) then
      sys.error("relink kit: the classpath must contain regular jars only")
    if names.exists(name => !name.matches("[A-Za-z0-9_+.-]+")) || names.distinct.size != names.size then
      sys.error("relink kit: unsafe or duplicate jar names")
    names
  }

  private def json(text: String): String = {
    if text.exists(character => character < ' ' || character == '\\' || character == '"') then
      sys.error("relink kit: metadata contains an unsafe character")
    "\"" + text + "\""
  }

  private def array(values: Seq[String]): String = values.map(json).mkString("[", ",", "]")

  def classpathSettings: Seq[Setting[?]] = Seq(
    slothJar := Def.uncached {
      sys.env.get("SLOTH_JAR").map(file).filter(_.isFile).getOrElse {
        sys.error("relink kit: set SLOTH_JAR to the Sloth CLI assembly; unpatched kits are refused")
      }
    },
    patchedClasspath := Def.uncached {
      val converter = fileConverter.value
      val inputs = (Runtime / fullClasspathAsJars).value.map(entry => converter.toPath(entry.data).toFile)
      val names = checkedNames(inputs)
      val sloth = slothJar.value
      val root = (ThisBuild / baseDirectory).value
      val verifier = root / "scripts" / "bundle" / "SlothVerify.java"
      val java = file(System.getProperty("java.home")) / "bin" / "java"
      val store = root / "target" / "sloth-store"
      val outputs = inputs.zip(names).map { case (input, name) =>
        store / sha(input) / sha(sloth) / sha(verifier) / name
      }
      val stale = inputs.zip(outputs).filter { case (_, output) =>
        val digest = file(output.getPath + ".sha256")
        !output.isFile || !digest.isFile || IO.read(digest).trim != sha(output)
      }
      val log = streams.value.log
      stale.foreach { case (input, output) =>
        IO.delete(file(output.getPath + ".sha256"))
        IO.copyFile(input, output)
        if !input.getName.startsWith("histmersion-") then {
          val exit = Process(
            Seq(
              java.getPath,
              "-jar",
              sloth.getPath,
              output.getPath,
              "--hierarchy-classpath",
              inputs.mkString(File.pathSeparator)
            )
          ).!(ProcessLogger(_ => (), line => log.warn(line)))
          if exit != 0 then sys.error(s"relink kit: Sloth failed on ${input.getName} (exit $exit)")
        }
      }
      if stale.nonEmpty then {
        val exit = Process(
          Seq(java.getPath, verifier.getPath, outputs.mkString(File.pathSeparator)) ++
            stale.flatMap { case (input, output) => Seq(input.getPath, output.getPath) }
        ).!(ProcessLogger(line => log.info(line), line => log.warn(line)))
        if exit != 0 then sys.error("relink kit: Sloth verification failed")
        stale.foreach { case (_, output) => IO.write(file(output.getPath + ".sha256"), sha(output)) }
      }
      outputs
    }
  )

  def settings(main: String): Seq[Setting[?]] = classpathSettings ++ Seq(
    relinkKit := Def.uncached {
      val jars = patchedClasspath.value :+ BuildStamp.buildStamp.value
      val names = checkedNames(jars)
      val converter = fileConverter.value
      val resolver = (LocalProject("plugin-resolver") / Runtime / fullClasspathAsJars).value
        .map(entry => converter.toPath(entry.data).toFile)
      val resolverNames = checkedNames(resolver)
      if !resolver.exists(jar =>
          Using.resource(JarFile(jar))(archive =>
            Option(archive.getJarEntry("com/histmersion/pluginresolver/pluginResolver.class")).isDefined
          )
        )
      then sys.error("relink kit: the resolver Runtime jars contain no pluginResolver entry point")
      val root = (ThisBuild / baseDirectory).value
      val options = NativeImage.nativeImageOptions.value
      if options.exists(option => option.exists(character => character == '/' || character == '\\' || character < ' '))
      then sys.error("relink kit: native-image options must be portable")
      val versions = IO
        .readLines(root / "scripts" / "bundle" / "graalvm-pins.txt")
        .filter(line => line.nonEmpty && !line.startsWith("#"))
        .map(_.split("\\s+").head)
        .distinct
      if versions.size != 1 then sys.error("relink kit: expected one exact GraalVM version in the pins")
      val modules = (Runtime / update).value.configurations
        .filter(_.configuration.name == "runtime")
        .flatMap(_.modules)
        .filterNot(_.evicted)
        .map(_.module)
        .map(module => s"${module.organization}:${module.name}:${module.revision}")
        .distinct
        .sorted
      val excluded = excludeDependencies.value.map(rule => s"${rule.organization}:${rule.name}").distinct.sorted
      val out = root / "target" / "kit"
      IO.delete(out)
      jars.foreach(jar => IO.copyFile(jar, out / "lib" / jar.getName))
      resolver.foreach(jar => IO.copyFile(jar, out / "tools" / "resolver" / jar.getName))
      IO.copyFile(slothJar.value, out / "tools" / "sloth.jar")
      IO.copyFile(root / "scripts" / "bundle" / "SlothVerify.java", out / "tools" / "SlothVerify.java")
      IO.writeLines(out / "classpath", names)
      IO.writeLines(out / "native-image.args", options)
      IO.writeLines(out / "main-class", Seq(main))
      IO.writeLines(out / "graalvm-version", versions)
      IO.writeLines(out / "modules", modules)
      IO.writeLines(out / "excludes", excluded)
      IO.writeLines(out / "tools" / "resolver" / "classpath", resolverNames)
      val payload = (out ** "*")
        .get()
        .filter(_.isFile)
        .map(path => IO.relativize(out, path).getOrElse(sys.error("relink kit: file outside kit")))
        .sorted
      IO.write(
        out / "kit.json",
        Seq(
          "{",
          "\"formatVersion\":1,",
          s"\"version\":${json(version.value)},",
          s"\"graalvmVersion\":${json(versions.head)},",
          s"\"mainClass\":${json(main)},",
          s"\"classpath\":${array(names)},",
          s"\"nativeImageArgs\":${array(options)},",
          s"\"resolverClasspath\":${array(resolverNames)},",
          s"\"files\":${array(payload)}",
          "}"
        ).mkString("", "\n", "\n")
      )
      IO.writeLines(out / "SHA256SUMS", (payload :+ "kit.json").sorted.map(path => s"${sha(out / path)}  $path"))
      streams.value.log.info(s"relink kit: ${jars.size} ordered jars at $out")
      out
    }
  )
}
