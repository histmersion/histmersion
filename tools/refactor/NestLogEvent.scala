//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

object NestLogEvent:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect {
      case importer: Importer
          if importer.ref.syntax == "util.log.Log" || importer.ref.syntax.startsWith("util.log.Log.Event") =>
        val reference = importer.ref
        (reference.pos.start, reference.pos.end, "util.log.LogService" + reference.syntax.stripPrefix("util.log.Log"))
    }
    edits.sortBy(-_._1).foldLeft(source) { case (text, (start, end, replacement)) =>
      text.patch(start, replacement, end - start)
    }

  def merged(events: String, service: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val eventTree = events.parse[Source].get
    val serviceTree = service.parse[Source].get
    val importers = (eventTree.collect { case declaration: Import => declaration } ++
      serviceTree.collect { case declaration: Import => declaration }).flatMap(_.importers)
    val imports = importers.groupBy(_.ref.syntax).toVector.sortBy(_._1).map { (reference, declarations) =>
      declarations.flatMap(_.importees.map(_.syntax)).distinct match
        case Seq(name) => s"import $reference.$name"
        case names     => s"import $reference.{${names.mkString(", ")}}"
    }
    val eventStart = eventTree.collect {
      case definition: Defn.Object if definition.name.value == "Log" =>
        definition.pos.start
    }.head
    val serviceStart = serviceTree.collect {
      case definition: Defn.Trait if definition.name.value == "LogService" =>
        definition.pos.start
    }.head
    val members = events.drop(eventStart).stripPrefix("object Log:\n")
    val definitions =
      service.drop(serviceStart).replace("object LogService:\n", "object LogService:\n" + members + "\n")
    rewritten("package com.histmersion\npackage util.log\n\n" + imports.mkString("\n") + "\n\n" + definitions)

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/nest-log-event-fixture")
      def read(name: String): String = Files.readString(root.resolve(name), UTF_8)
      val expected = read("merged.scala.txt")
      require(merged(read("event.scala.txt"), read("service.scala.txt")) == expected)
      val imports = read("imports.before.scala.txt")
      val changed = read("imports.after.scala.txt")
      require(rewritten(imports) == changed)
      require(rewritten(changed) == changed)
      require(rewritten(expected) == expected)
      println("service event fixtures and idempotence passed")
    else if arguments.toVector == Vector("--merge") then
      val root = Path.of("modules/util/log/model/src/main/scala/com/histmersion/util/log")
      val service = root.resolve("LogService.scala")
      val events = root.resolve("Log.scala")
      val changed = merged(Files.readString(events, UTF_8), Files.readString(service, UTF_8))
      val _ = Files.writeString(service, changed, UTF_8)
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
