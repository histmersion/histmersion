package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object Stylesheet {
  val ruleId: String = "E-STYLESHEET"
  val path: String = "modules/web-kernel/src/main/css/style.css"
  val generatedPackage: String = "com.histmersion.web.kernel.style"
  val wirePackage: String = "com.histmersion.api.kernel.style"
  val generatingParts: Set[String] = Set("wire-kernel", "wire-kernel-js")
  val users: Seq[String] = Seq("modules/web-kernel", "modules/web")

  def referencingParts(parts: Seq[Part]): Seq[String] = {
    @scala.annotation.tailrec
    def closure(seeing: Set[String]): Set[String] = {
      val grown = seeing ++ parts.filter(_.dependsOn.exists(seeing.contains)).map(_.id)
      if grown == seeing then seeing else closure(grown)
    }
    val seeing = closure(generatingParts)
    parts.map(_.id).filter(id => seeing.contains(id) && id != WebAssets.webProject)
  }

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
      "package com.histmersion",
      s"package ${packageName.stripPrefix("com.histmersion.")}",
      "",
      s"enum $typeName(val name: String) derives CanEqual:"
    ) ++ cases).mkString("", "\n", "\n")
  }

  def unreferenced(parsed: Parsed, uses: Set[StyleUses.Use], scala: Seq[String]): Seq[String] = {
    val words = scala.flatMap(_.split("[^A-Za-z0-9_]+")).toSet
    val classes = parsed.classes
      .filterNot(name => uses.contains(StyleUses.Use("Class", caseName(name))) || words.contains(caseName(name)))
      .map(name => s"the class .$name is named by no page source or compiled page code (Class.${caseName(name)})")
    val tokens = parsed.tokens
      .filterNot(name =>
        parsed.referencedTokens.contains(name) || uses.contains(StyleUses.Use("Token", caseName(name))) ||
          words.contains(caseName(name))
      )
      .map(name => s"the token --$name is used by no rule and named by no page source or compiled page code")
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
    read(root).toSeq.flatMap(parsed => collisions(parsed.classes) ++ collisions(parsed.tokens) ++ undefined(parsed))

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

  private val referencedClasses: Def.Initialize[Task[Seq[File]]] = Def.taskDyn {
    val users = referencingParts(Architecture.parts)
    Def.task {
      val _ = users.map(id => LocalProject(id) / Compile / compile).join.value
      users.map(id => LocalProject(id) / Compile / classDirectory).join.value
    }
  }

  val checked: Seq[Setting[?]] = Seq(
    check := Def.uncached(refuse(problems((ThisBuild / baseDirectory).value), "§4")),
    Compile / compile := Def.uncached {
      val analysis = (Compile / compile).dependsOn(check).value
      val own = (Compile / classDirectory).value
      val users = referencedClasses.value
      val root = (ThisBuild / baseDirectory).value
      val sources = Stylesheet.users
        .map(root / _)
        .flatMap(directory => (directory ** "*.scala").get())
        .filterNot(_.getAbsolutePath.contains(s"${java.io.File.separator}target${java.io.File.separator}"))
        .map(IO.read(_))
      read(root).foreach(parsed => refuse(unreferenced(parsed, StyleUses.referenced(own +: users), sources), "§7"))
      analysis
    }
  )
}
