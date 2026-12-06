package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object Stylesheet {
  val ruleId: String = "E-STYLESHEET"
  val path: String = "modules/web-kernel/src/main/css/style.css"
  val webPackage: String = "com.histmersion.web.kernel.style"
  val wirePackage: String = "com.histmersion.api.kernel.style"
  val users: Seq[String] = Seq("modules/web-kernel", "modules/web")

  final case class Parsed(classes: Seq[String], tokens: Seq[String], referencedTokens: Set[String])

  private val comment = "(?s)/\\*.*?\\*/".r
  private val quoted = "\"[^\"]*\"|'[^']*'".r
  private val attribute = "\\[[^\\]]*\\]".r
  private val classSelector = "\\.(-?[_a-zA-Z][_a-zA-Z0-9-]*)".r
  private val tokenDefinition = "(?<![A-Za-z0-9_-])(--[A-Za-z0-9_-]+)\\s*:".r
  private val tokenReference = "var\\(\\s*(--[A-Za-z0-9_-]+)".r

  def parse(css: String): Parsed = {
    val text = comment.replaceAllIn(css, "")
    val classes = scala.collection.mutable.LinkedHashSet.empty[String]
    val tokens = scala.collection.mutable.LinkedHashSet.empty[String]
    val referenced = scala.collection.mutable.Set.empty[String]
    val prelude = new StringBuilder
    val declarations = new StringBuilder
    var blocks = List.empty[Boolean]
    text.foreach {
      case '{' =>
        val head = prelude.toString.trim
        prelude.clear()
        if head.startsWith("@") then blocks = false :: blocks
        else {
          val selector = attribute.replaceAllIn(quoted.replaceAllIn(head, ""), "")
          classSelector.findAllMatchIn(selector).foreach(found => classes += found.group(1))
          blocks = true :: blocks
        }
      case '}' =>
        if blocks.headOption.contains(true) then {
          val body = declarations.toString
          tokenDefinition.findAllMatchIn(body).foreach(found => tokens += found.group(1).stripPrefix("--"))
          tokenReference.findAllMatchIn(body).foreach(found => referenced += found.group(1).stripPrefix("--"))
          declarations.clear()
        }
        prelude.clear()
        blocks = blocks.drop(1)
      case other =>
        if blocks.headOption.contains(true) then declarations.append(other) else prelude.append(other)
    }
    Parsed(classes.toSeq, tokens.toSeq, referenced.toSet)
  }

  def caseName(name: String): String = {
    val words = name.split("[^A-Za-z0-9]+").toSeq.filter(_.nonEmpty).map(word => word.head.toUpper.toString + word.tail)
    val joined = words.mkString
    if joined.headOption.exists(_.isDigit) then s"N$joined" else joined
  }

  def collisions(names: Seq[String]): Seq[String] =
    names
      .groupBy(caseName)
      .collect { case (scalaName, spelled) if spelled.size > 1 => s"$scalaName stands for ${spelled.mkString(", ")}" }
      .toSeq
      .sorted

  def source(packageName: String, typeName: String, names: Seq[String]): String = {
    val cases = names.map(name => s"""  case ${caseName(name)} extends $typeName("$name")""")
    (Seq(
      s"package $packageName",
      "",
      s"enum $typeName(val name: String) derives CanEqual:"
    ) ++ cases).mkString("", "\n", "\n")
  }

  def unused(parsed: Parsed, scala: Seq[String]): Seq[String] = {
    val words = scala.flatMap(_.split("[^A-Za-z0-9_]+")).toSet
    val classes = parsed.classes
      .filterNot(name => words.contains(caseName(name)))
      .map(name => s"the class .$name is used by no page source")
    val tokens = parsed.tokens
      .filterNot(name => parsed.referencedTokens.contains(name) || words.contains(caseName(name)))
      .map(name => s"the token --$name is used by no rule and no page source")
    classes ++ tokens
  }

  def unreferenced(parsed: Parsed, uses: Set[StyleUses.Use]): Seq[String] = {
    val classes = parsed.classes
      .filterNot(name => uses.contains(StyleUses.Use("Class", caseName(name))))
      .map(name => s"the class .$name is referenced by no compiled page code (Class.${caseName(name)})")
    val tokens = parsed.tokens
      .filterNot(name =>
        parsed.referencedTokens.contains(name) || uses.contains(StyleUses.Use("Token", caseName(name)))
      )
      .map(name => s"the token --$name is used by no rule and referenced by no compiled page code")
    classes ++ tokens
  }

  def undefined(parsed: Parsed): Seq[String] =
    (parsed.referencedTokens -- parsed.tokens).toSeq.sorted.map(name => s"var(--$name) names no token")

  private val canaryClass: String = "canary-unused"

  def read(root: File): Option[Parsed] = {
    val file = root / path
    val parsed = Option.when(file.isFile)(parse(IO.read(file)))
    if Canary.is(ruleId) then
      Some(
        parsed.fold(Parsed(Seq(canaryClass), Seq.empty, Set.empty))(found =>
          found.copy(classes = found.classes :+ canaryClass)
        )
      )
    else parsed
  }

  def problems(root: File): Seq[String] =
    read(root).toSeq.flatMap { parsed =>
      val sources = users
        .map(root / _)
        .flatMap(directory => (directory ** "*.scala").get())
        .filterNot(_.getAbsolutePath.contains(s"${java.io.File.separator}target${java.io.File.separator}"))
        .map(IO.read(_))
      collisions(parsed.classes) ++ collisions(parsed.tokens) ++ undefined(parsed) ++ unused(parsed, sources)
    }

  def generator(packageName: String): Seq[Setting[?]] = Seq(
    Compile / sourceGenerators += Def.task {
      val root = (ThisBuild / baseDirectory).value
      val out = (Compile / sourceManaged).value / "histmersion" / "style"
      read(root).toSeq.flatMap { parsed =>
        Seq("Class" -> parsed.classes, "Token" -> parsed.tokens).collect {
          case (typeName, names) if names.nonEmpty =>
            val file = out / s"$typeName.scala"
            IO.write(file, source(packageName, typeName, names))
            file
        }
      }
    }.taskValue
  )

  val check = taskKey[Unit](s"$ruleId: every class and token of style.css is used, defined once and named once")

  private def refuse(found: Seq[String], section: String): Unit =
    if found.nonEmpty then
      throw new MessageOnlyException(
        found.map(problem => s"[$ruleId] $problem in $path (rewrite/design/web.md $section)").mkString("\n")
      )

  val referenceUsers: Seq[String] = Seq("web-kernel")

  val checked: Seq[Setting[?]] = Seq(
    check := Def.uncached(refuse(problems((ThisBuild / baseDirectory).value), "§4")),
    Compile / compile := Def.uncached {
      val analysis = (Compile / compile).dependsOn(check).value
      val own = (Compile / classDirectory).value
      val users = referenceUsers.map(id => LocalProject(id) / Compile / classDirectory).join.value
      val root = (ThisBuild / baseDirectory).value
      read(root).foreach(parsed => refuse(unreferenced(parsed, StyleUses.referenced(own +: users)), "§7"))
      analysis
    }
  )
}
