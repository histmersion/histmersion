//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*
import scala.annotation.tailrec

object SharedTransactionState:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val after = joined(joined(cells(cells(source))))
    val _ = after.parse[Source].get
    after

  private def joined(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    def ancestry(node: Tree): List[Tree] = node.parent.toList.flatMap(parent => parent :: ancestry(parent))
    def called(body: Tree, known: Set[String]): Boolean =
      def own(function: Term): Boolean = function match
        case Term.Name(name)                                            => known(name)
        case Term.Select(qualifier, name) if qualifier.syntax == "this" => known(name.value)
        case Term.ApplyType(function, _)                                => own(function)
        case _                                                          => false
      body.collect { case call: Term.Apply if own(call.fun) => call }.nonEmpty
    val edits = tree.collect {
      case method: Defn.Def
          if !method.mods.exists {
            case _: Mod.Private | _: Mod.Protected => true
            case _                                 => false
          } && method.decltpe.exists(_.syntax.startsWith("Either[Problems,")) &&
            !ancestry(method).takeWhile(!_.isInstanceOf[Defn.Class]).exists(_.isInstanceOf[Defn.Def]) =>
        ancestry(method).collectFirst { case cls: Defn.Class => cls }.filter(_.name.value == "InMemory").flatMap { cls =>
          cls.ctor.paramClauses.flatMap(_.values).find(_.decltpe.exists(_.syntax.startsWith("SharedState["))).flatMap {
            parameter =>
              val receiver = parameter.name.value
              val members = cls.templ.stats.collect { case definition: Defn.Def => definition }
              val mutations = Set("set", "updateAndGet", "getAndUpdate", "getAndSet", "compareAndSet")
              val direct = members
                .filter(
                  _.body
                    .collect {
                      case Term.Select(qualifier, name) if qualifier.syntax == receiver && mutations(name.value) => name
                      case call: Term.Apply
                          if Set("CatalogueState.updated", "CatalogueState.changed", "CatalogueState.compareAndSet")(
                            call.fun.syntax
                          ) &&
                            call.argClause.values.exists(_.syntax == receiver) =>
                        call
                    }
                    .nonEmpty
                )
                .map(_.name.value)
                .toSet
              @tailrec def writers(known: Set[String]): Set[String] =
                val next = known ++ members
                  .filter(definition => called(definition.body, known))
                  .map(_.name.value)
                if next == known then known else writers(next)
              def counterparts(entries: Set[String]): Set[String] = ancestry(cls)
                .collectFirst { case companion: Defn.Object => companion }
                .toList
                .flatMap(_.templ.stats.collect {
                  case implementation: Defn.Class if implementation.name.value == "Implementation" => implementation
                })
                .flatMap { implementation =>
                  val transactors = implementation.ctor.paramClauses
                    .flatMap(_.values)
                    .filter(_.decltpe.exists(_.syntax.contains("Transactor")))
                    .map(_.name.value)
                    .toSet
                  val definitions = implementation.templ.stats.collect { case definition: Defn.Def => definition }
                  val scopes = definitions.flatMap { definition =>
                    definition.body
                      .collect {
                        case selected @ Term.Select(Term.Name(qualifier), name)
                            if transactors(qualifier) && Set("write", "atomically", "readOnly")(name.value) =>
                          selected
                      }
                      .sortBy(_.pos.start)
                      .headOption
                      .map(selected => definition.name.value -> selected.name.value)
                  }.toMap
                  val opened = scopes.collect { case (name, entry) if entries(entry) => name }.toSet
                  @tailrec def delegated(known: Set[String]): Set[String] =
                    val next = known ++ definitions
                      .filter(definition => !scopes.contains(definition.name.value) && called(definition.body, known))
                      .map(_.name.value)
                    if next == known then known else delegated(next)
                  delegated(opened)
                }
                .toSet
              val write = (writers(direct) ++ counterparts(Set("write", "atomically")))(method.name.value)
              val reading = counterparts(Set("readOnly"))(method.name.value)
              val atomic = counterparts(Set("atomically"))(method.name.value)
              val entry = if atomic then Some("atomically")
              else if reading then Some("readOnly")
              else Option.when(write)("joined")
              val returned = method.body.collect {
                case returned: Term.Return
                    if ancestry(returned).collectFirst { case definition: Defn.Def => definition }.contains(method) =>
                  returned
              }
              require(
                entry.isEmpty || returned.isEmpty,
                s"${method.name.value}: rewrite local returns before adding a shared scope"
              )
              val wrapped = method.body match
                case call: Term.Apply
                    if Set(s"$receiver.joined", s"$receiver.readOnly", s"$receiver.atomically")(call.fun.syntax) =>
                  call.argClause.values.headOption.map(body => (call.fun.syntax, body))
                case _ => None
              if entry.nonEmpty && wrapped.isEmpty then
                val column = method.pos.startColumn
                val indent = " " * (column + 4)
                def normalized(term: Tree): String =
                  val lines = term.syntax.reverse
                    .dropWhile(character => character.isWhitespace || character == ';')
                    .reverse
                    .linesIterator
                    .toList
                  val margin = lines
                    .drop(1)
                    .filter(_.nonEmpty)
                    .map(_.takeWhile(_.isWhitespace).length)
                    .minOption
                    .fold(term.pos.startColumn)(_.min(term.pos.startColumn))
                  (lines.head :: lines.drop(1).map(_.drop(margin))).mkString("\n")
                val statements = method.body match
                  case block: Term.Block => block.stats.map(normalized)
                  case term              => List(normalized(term))
                val body = statements.mkString(";\n").linesIterator.mkString("\n" + indent)
                Some(
                  (
                    method.body.pos.start,
                    method.body.pos.end,
                    s"$receiver.${entry.get} {\n$indent$body\n${" " * (column + 2)}}"
                  )
                )
              else if wrapped.exists((name, _) => !entry.exists(value => name == s"$receiver.$value")) then
                wrapped.map((_, body) => (method.body.pos.start, method.body.pos.end, body.syntax))
              else None
          }
        }
    }.flatten
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, end, replacement)) =>
      text.substring(0, start) + replacement + text.substring(end)
    }

  private def cells(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val memory = source.contains("InMemory")
    def ancestry(node: Tree): List[Tree] = node.parent.toList.flatMap(parent => parent :: ancestry(parent))
    def stateName(name: String): Boolean =
      Set("state", "records", "persisted", "placed", "items", "written", "file", "kept", "jobState").contains(name)
    def stateType(tpe: Tree): Boolean =
      List(
        "CatalogueState",
        "LibraryState",
        "MediaState",
        "ResearchState",
        "Record.Fates",
        "OpenWork.Snapshot",
        "Page.File.Text"
      )
        .exists(tpe.syntax.contains) || memory && tpe.syntax.contains("State")
    val names = tree.collect {
      case name: Name
          if name.value == "AtomicReference" && !ancestry(name).exists(_.isInstanceOf[Import]) &&
            ancestry(name).exists {
              case applied: Type.Apply   => stateType(applied)
              case parameter: Term.Param => memory && stateName(parameter.name.value)
              case value: Defn.Val       =>
                memory && value.pats.exists {
                  case Pat.Var(name) => stateName(name.value)
                  case _             => false
                }
              case application: Term.Apply =>
                application.fun.syntax.endsWith("InMemory") ||
                application.fun.syntax == "AtomicReference" && application.argClause.values.exists(value =>
                  stateType(value) || Set("seeded", "library", "research", "state")
                    .contains(value.syntax) || value.syntax.endsWith(".state")
                )
              case init: Init =>
                init.tpe.syntax == "AtomicReference" && init.argClauses
                  .flatMap(_.values)
                  .exists(value =>
                    stateType(value) || Set("seeded", "library").contains(value.syntax) || value.syntax
                      .endsWith(".state")
                  )
              case _ => false
            } =>
        name
    }
    val reads = tree.collect {
      case selected: Term.Select
          if source.contains("database.SharedState") && selected.name.value == "get" &&
            stateName(selected.qual.syntax) && !selected.parent.exists {
              case applied: Term.Apply => applied.fun eq selected
              case _                   => false
            } =>
        (selected.pos.start, selected.pos.end, selected.syntax + "()")
    }
    val arguments = tree.collect {
      case application: Term.Apply
          if source.contains("database.SharedState") && application.argClause.values.size == 2 =>
        application.fun match
          case Term.Select(qualifier, name) if name.value == "compareAndSet" && stateName(qualifier.syntax) =>
            application.argClause.values.zip(List("before", "after")).collect {
              case (argument, name) if !argument.isInstanceOf[Term.Assign] =>
                (argument.pos.start, argument.pos.start, name + " = ")
            }
          case _ => Nil
    }.flatten
    val remaining = tree.collect {
      case name: Name
          if name.value == "AtomicReference" &&
            !ancestry(name).exists(_.isInstanceOf[Import]) && !names.exists(_.pos == name.pos) =>
        name
    }
    val imports = tree.collect {
      case imported: Import if remaining.isEmpty && (names.nonEmpty || source.contains("database.SharedState")) =>
        val kept = imported.importers.flatMap { importer =>
          if importer.ref.syntax == "java.util.concurrent.atomic" then
            val selected = importer.importees.filterNot {
              case Importee.Name(name) => name.value == "AtomicReference"
              case _                   => false
            }
            Option.when(selected.nonEmpty)(importer.copy(importees = selected))
          else Some(importer)
        }
        Option.when(kept != imported.importers)(
          (imported.pos.start, imported.pos.end, if kept.isEmpty then "" else Import(kept).syntax)
        )
    }.flatten
    if names.isEmpty && reads.isEmpty && arguments.isEmpty && imports.isEmpty then source
    else
      val edits = arguments ++ reads ++ names.map(name => (name.pos.start, name.pos.end, "SharedState")) ++ imports
      val replaced =
        edits.sortBy(edit => (edit._1, edit._2)).reverse.foldLeft(source) { case (text, (start, end, replacement)) =>
          text.substring(0, start) + replacement + text.substring(end)
        }
      val insertion = tree
        .collect { case imported: Import => imported.pos.start }
        .minOption
        .getOrElse(throw IllegalArgumentException("a state source needs its import section"))
      if source.contains("import util.database.SharedState") || source.contains(
          "import com.histmersion.util.database.SharedState"
        )
      then replaced
      else
        replaced.substring(0, insertion) + "import com.histmersion.util.database.SharedState\n" + replaced.substring(
          insertion
        )

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/shared-transaction-state-fixture")
      val before = Files.readString(root.resolve("input.scala.txt"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(before) == expected, rewritten(before))
      require(rewritten(expected) == expected)
      val control = Files.readString(root.resolve("control.scala.txt"), UTF_8)
      require(rewritten(control) == control)
      val nested = rewritten(Files.readString(root.resolve("nested.scala.txt"), UTF_8))
      require(nested.split("state.joined", -1).length == 2)
      require(rewritten(nested) == nested)
      val reading = rewritten(Files.readString(root.resolve("reading.scala.txt"), UTF_8))
      require(!reading.contains("state.joined"))
      require(rewritten(reading) == reading)
      val returning =
        scala.util.Try(rewritten(Files.readString(root.resolve("returning.scala.txt"), UTF_8))).failed.toOption
      require(returning.exists(_.getMessage.contains("rewrite local returns")))
      val refused = rewritten(Files.readString(root.resolve("refused.scala.txt"), UTF_8))
      require(refused.contains("state.joined"))
      require(rewritten(refused) == refused)
      val file = rewritten(Files.readString(root.resolve("file.scala.txt"), UTF_8))
      require(!file.contains("AtomicReference"))
      require(file.contains("SharedState[Option[Page.File.Text]]"))
      require(file.contains("file.get()"))
      require(rewritten(file) == file)
      val grouped = rewritten(Files.readString(root.resolve("grouped.scala.txt"), UTF_8))
      require(!grouped.contains("AtomicReference"))
      require(grouped.contains("AtomicLong"))
      require(rewritten(grouped) == grouped)
      val shared = rewritten(Files.readString(root.resolve("shared.scala.txt"), UTF_8))
      require(!shared.contains("AtomicReference"))
      require(shared.contains("kept.get()"))
      require(rewritten(shared) == shared)
      val scoped = rewritten(Files.readString(root.resolve("scoped-reading.scala.txt"), UTF_8))
      require(scoped.contains("state.readOnly"))
      require(!scoped.contains("state.joined"))
      require(rewritten(scoped) == scoped)
      val atomic = rewritten(Files.readString(root.resolve("scoped-writing.scala.txt"), UTF_8))
      require(atomic.contains("state.atomically"))
      require(!atomic.contains("state.joined"))
      require(rewritten(atomic) == atomic)
      val members = rewritten(Files.readString(root.resolve("member-calls.scala.txt"), UTF_8))
      require(members.split("state.readOnly", -1).length == 2)
      require(members.split("state.atomically", -1).length == 2)
      require(rewritten(members) == members)
      val separated = rewritten(Files.readString(root.resolve("tuple.scala.txt"), UTF_8))
      given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
      require(
        separated
          .parse[Source]
          .get
          .collect {
            case block: Term.Block if block.stats.size == 2 && block.stats.last.isInstanceOf[Term.Match] => block
          }
          .nonEmpty
      )
      println("shared state: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
