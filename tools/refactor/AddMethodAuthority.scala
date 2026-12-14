//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object AddMethodAuthority:
  def rewritten(source: String, method: String, authority: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val signatures = tree.collect {
      case definition: Defn.Def if definition.name.value == method =>
        definition.decltpe.map(tpe => (definition.pos.start, tpe.pos.start))
      case declaration: Decl.Def if declaration.name.value == method =>
        Some((declaration.pos.start, declaration.decltpe.pos.start))
    }.flatten
    val positions = signatures.flatMap { case (start, end) =>
      val colon = source.lastIndexOf(':', end)
      val signature = source.substring(start, colon)
      if signature.contains("(using " + authority + ")") then None
      else
        require(!signature.contains("(using"), "an existing authority needs manual review")
        Some(colon)
    }
    positions.sorted.reverse.foldLeft(source)((text, at) =>
      text.substring(0, at) + "(using " + authority + ")" + text.substring(at)
    )

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/method-authority-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before, "exclusive", "Granted.SettingsWrite") == expected)
      require(rewritten(expected, "exclusive", "Granted.SettingsWrite") == expected)
      println("Method authority: fixture and idempotence passed")
    else
      require(arguments.length >= 3, "method, authority and paths are required")
      val method = arguments(0)
      val authority = arguments(1)
      arguments.drop(2).foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before, method, authority)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"added $authority to $method in $file")
      }
