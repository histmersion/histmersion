package com.histmersion
package cli.kernel

import api.kernel.operation.{Command, Projection}
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import java.util.Locale

final class FileProjection(
    files: FileAccess,
    exchange: FileProjection.Exchange
)(using
    console: Console
):
  private def local[A](result: Either[String, A]): Either[FileProjection.Failure, A] =
    result.left.map(sentence => FileProjection.Failure(sentence, Exit.Usage))

  private def parsed(text: String): Either[FileProjection.Failure, Json] =
    Fields.decoded(text).left.map(sentence => FileProjection.Failure(sentence, Exit.Fault))

  def run(
      invocation: Invocation,
      listing: Command.Listing,
      waiting: JobProjection.Wait = JobProjection.Wait.Follow
  ): Either[FileProjection.Failure, Exit] =
    invocation.command.projection.flatMap(_.job) match
      case Some(job) =>
        val selected = if invocation.query.contains(job.noWait.spelled -> "true") then JobProjection.Wait.Return
        else waiting
        local(Fields.projected(invocation, files)).flatMap(asked =>
          JobProjection(exchange).run(asked, listing, job, selected)
        )
      case None =>
        invocation.command.projection.flatMap(_.transfer) match
          case Some(transfer) => TransferProjection(exchange).run(invocation, listing, transfer)
          case None           => notes(invocation, listing)

  private def notes(invocation: Invocation, listing: Command.Listing): Either[FileProjection.Failure, Exit] =
    invocation.command.projection.flatMap(_.files) match
      case None                                                                     => sent(invocation, listing)
      case Some(Projection.Files.Import(_, _, _, _, _)) if invocation.body.nonEmpty => Right(exchange.show(invocation))
      case Some(Projection.Files.Seed(_, _, _, _)) if invocation.body.nonEmpty      => Right(exchange.show(invocation))
      case Some(Projection.Files.Seed(sources, directory, resolve, articles))       =>
        invocation.captures.headOption.filter(files.directory) match
          case None       => sent(invocation, listing)
          case Some(path) =>
            seeded(
              invocation,
              listing,
              path,
              sources = sources,
              directory = directory,
              resolve = resolve,
              articles = articles
            )
      case Some(Projection.Files.Import(target, note, mode, follow, identity)) =>
        imported(invocation, listing, target = target, note = note, mode = mode, follow = follow, identity = identity)
      case Some(Projection.Files.Export(index, placement, note)) =>
        exported(invocation, listing, index, placement, note)
      case Some(Projection.Files.Mirror(render, sections)) =>
        mirrored(invocation, listing, render, sections)

  private def sent(invocation: Invocation, listing: Command.Listing): Either[FileProjection.Failure, Exit] =
    local(Fields.projected(invocation, files))
      .flatMap(prepared => local(ActionProjection(listing).projected(original = invocation, prepared = prepared)))
      .map(exchange.show)

  private def seeded(
      invocation: Invocation,
      listing: Command.Listing,
      path: String,
      sources: Vector[Command.Word],
      directory: Command.Segment.Text,
      resolve: Vector[Command.Word],
      articles: Vector[Command.Word]
  ): Either[FileProjection.Failure, Exit] =
    val trimmed = path.stripSuffix("/")
    val named = directory.spelled
    val below = s"$trimmed/$named"
    val (notes, root) =
      if files.directory(below) then (below, Some(trimmed))
      else if trimmed.split('/').lastOption.contains(named) then
        (
          trimmed,
          Some(trimmed.dropRight(named.length).stripSuffix("/")).map(parent => if parent.isEmpty then "/" else parent)
        )
      else (trimmed, None)
    val forced = invocation.query.filter(_ == ("force" -> "true"))
    def each(words: Vector[Command.Word], folder: String): Either[FileProjection.Failure, Exit] =
      command(listing, words).flatMap { target =>
        target.projection.flatMap(_.files) match
          case Some(Projection.Files.Import(into, note, mode, follow, identity)) =>
            imported(
              Invocation(target, Vector(folder), forced, None, invocation.output),
              listing,
              target = into,
              note = note,
              mode = mode,
              follow = follow,
              identity = identity
            )
          case _ =>
            Left(FileProjection.Failure(s"${words.map(_.spelled).mkString(" ")} reads no note files", Exit.Fault))
      }
    console.line(s"seeding notes from $notes on this machine")
    for
      noted <- each(sources, notes)
      unify <- command(listing, resolve)
      unified = exchange.show(Invocation(unify, Vector.empty, Vector.empty, None, invocation.output))
      written <- root.fold[Either[FileProjection.Failure, Exit]](Right(Exit.Done))(each(articles, _))
    yield Vector(noted, unified, written).find(_ != Exit.Done).getOrElse(Exit.Done)

  private def command(listing: Command.Listing, words: Vector[Command.Word]): Either[FileProjection.Failure, Command] =
    local(
      listing.commands
        .find(_.words == words)
        .toRight(s"the server has no command ${words.map(_.spelled).mkString(" ")}")
    )

  private def kind(parent: String, note: Projection.Note): String =
    val name = parent.trim.toLowerCase(Locale.ROOT)
    if name.length > 1 && name.endsWith("s") && !note.kinds.exists(_.spelled == name) then name.dropRight(1)
    else name

  private def imported(
      invocation: Invocation,
      listing: Command.Listing,
      target: Vector[Command.Word],
      note: Projection.Note,
      mode: Projection.Mode,
      follow: Vector[Command.Word],
      identity: Option[Projection.Lookup]
  ): Either[FileProjection.Failure, Exit] =
    for
      destination <- command(listing, target)
      path <- local(invocation.captures.headOption.toRight("the command needs its file or directory"))
      paths <- mode match
        case Projection.Mode.Single    => local(files.read(path)).map(_ => Vector(path))
        case Projection.Mode.Directory =>
          local(files.read(path).map(_ => Vector(path)).orElse(files.notes(path, note.skip.map(_.spelled).toSet)))
    yield
      var imported = 0
      var skipped = Vector.empty[String]
      var failed = Vector.empty[String]
      var exit = Exit.Done
      paths.zipWithIndex.foreach { (path, index) =>
        console.line(s"${(index + 1).toString}/${paths.size.toString} $path")
        val result = for
          prepared <- local(files.note(path, note.input.local))
          source = prepared.note
          fallback = invocation.query
            .collectFirst { case ("kind", value) => value }
            .getOrElse(kind(source.parent, note))
          force = mode == Projection.Mode.Single || invocation.query.contains("force" -> "true")
          body = Fields.objectOf(
            Vector(
              note.input.text.spelled -> Json.fromString(source.text),
              note.input.slug.spelled -> Json.fromString(source.name.stripSuffix(".md")),
              note.input.kind.spelled -> Json.fromString(fallback),
              note.input.mtime.spelled -> Json.fromLong(source.modified),
              note.input.force.spelled -> Json.fromBoolean(force),
              note.input.strict.spelled -> Json.fromBoolean(invocation.query.contains("strict" -> "true"))
            ).filterNot((name, _) => note.input.omit.exists(_.spelled == name)) ++ prepared.fields
          )
          answer <- exchange.send(
            Invocation(destination, Vector.empty, Vector.empty, Some(writeToString(body)), invocation.output)
          )
          decoded <- parsed(answer.body)
          count <- Fields
            .at(decoded, Vector(note.result.imported.spelled))
            .flatMap(_.asNumber)
            .flatMap(_.toInt)
            .toRight(FileProjection.Failure("the server's import count cannot be read", Exit.Fault))
          omitted <- strings(decoded, note.result.skipped.spelled)
          failures <- strings(decoded, note.result.failed.spelled)
        yield
          imported += count
          skipped = skipped ++ omitted
          failed = failed ++ failures
          if count > 0 && mode == Projection.Mode.Single && follow.nonEmpty then
            command(listing, follow).foreach { lint =>
              val followed =
                identityOf(listing, identity, response = decoded, request = body, path = note.result.slug).map { slug =>
                  val _ = exchange.show(Invocation(lint, Vector(slug), Vector.empty, None, invocation.output))
                }
              followed.left.foreach { problem =>
                failed = failed :+ s"$path: ${problem.sentence}"
                exit = problem.exit
              }
            }
        result.left.foreach { problem =>
          failed = failed :+ s"$path: ${problem.sentence}"
          if mode == Projection.Mode.Single then exit = problem.exit
        }
      }
      console.line(
        s"imported ${imported.toString}, skipped ${skipped.size.toString} (newer in DB), failed ${failed.size.toString}"
      )
      skipped.take(10).foreach(name => console.line(s"  ~ $name"))
      failed.take(10).foreach(problem => console.problem(s"  ! $problem"))
      exit

  private def identityOf(
      listing: Command.Listing,
      lookup: Option[Projection.Lookup],
      response: Json,
      request: Json,
      path: Vector[Command.Parameter.Name]
  ): Either[FileProjection.Failure, String] =
    lookup match
      case None =>
        Fields
          .at(response, path.map(_.spelled))
          .flatMap(_.asString)
          .toRight(FileProjection.Failure("the server's note identity cannot be read", Exit.Fault))
      case Some(lookup) =>
        for
          target <- command(listing, lookup.command)
          answer <- exchange.send(
            Invocation(
              target,
              Vector.empty,
              lookup.parameters.map(value => value.name.spelled -> value.text.spelled),
              Some(writeToString(request))
            )
          )
          decoded <- parsed(answer.body)
          identity <- Fields
            .at(decoded, lookup.path.map(_.spelled))
            .flatMap(_.asString)
            .toRight(FileProjection.Failure("the server's note identity cannot be read", Exit.Fault))
        yield identity

  private def strings(json: Json, name: String): Either[FileProjection.Failure, Vector[String]] =
    Fields
      .at(json, Vector(name))
      .flatMap(_.asArray)
      .filter(_.forall(_.asString.isDefined))
      .map(_.flatMap(_.asString))
      .toRight(FileProjection.Failure(s"the server's $name cannot be read", Exit.Fault))

  private def exported(
      invocation: Invocation,
      listing: Command.Listing,
      index: Vector[Command.Word],
      placement: Projection.Lookup,
      note: Projection.Note
  ): Either[FileProjection.Failure, Exit] =
    for
      directory <- local(invocation.captures.headOption.toRight("the command needs its directory"))
      _ <- local(files.prepare(directory))
      catalogue <- command(listing, index)
      lookup <- command(listing, placement.command)
      answer <- exchange.send(Invocation(catalogue, Vector.empty, Vector.empty, None))
      decoded <- parsed(answer.body)
      slugs <- decoded.asArray
        .filter(_.forall(_.asString.isDefined))
        .map(_.flatMap(_.asString))
        .toRight(FileProjection.Failure("the server's slugs cannot be read", Exit.Fault))
    yield
      var failed = Vector.empty[String]
      slugs.zipWithIndex.foreach { (slug, position) =>
        console.line(s"${(position + 1).toString}/${slugs.size.toString} $slug")
        val result = for
          answer <- exchange.send(Invocation(invocation.command, Vector(slug), Vector.empty, None))
          metadata <- exchange.send(
            Invocation(
              lookup,
              Vector(slug),
              placement.parameters.map(value => value.name.spelled -> value.text.spelled),
              None
            )
          )
          decoded <- parsed(metadata.body)
          kind <- Fields
            .at(decoded, placement.path.map(_.spelled))
            .flatMap(_.asString)
            .toRight(FileProjection.Failure("the server's note kind cannot be read", Exit.Fault))
          _ <- local(files.write(directory = directory, relative = s"$kind/$slug.md", text = answer.body))
        yield ()
        result.left.foreach(problem => failed = failed :+ s"$slug: ${problem.sentence}")
      }
      console.line(
        s"exported ${(slugs.size - failed.size).toString} ${note.noun.spelled}(s) to $directory, failed ${failed.size.toString}"
      )
      failed.take(10).foreach(problem => console.problem(s"  ! $problem"))
      if failed.isEmpty then Exit.Done else Exit.Refused

  private def mirrored(
      invocation: Invocation,
      listing: Command.Listing,
      render: Vector[Command.Word],
      sections: Vector[Projection.Section]
  ): Either[FileProjection.Failure, Exit] =
    def text(entry: Json, name: String): Option[String] = Fields.at(entry, Vector(name)).flatMap(_.asString)
    val sectionOptions = sections.flatMap(section => Vector(section.directory.spelled, section.skip.spelled)).toSet
    def skipped(name: String): Boolean =
      sections.exists(section =>
        section.name.spelled == name && invocation.query.contains(section.skip.spelled -> "true")
      )
    def placed(directory: String, name: String, path: String): (String, String) =
      sections
        .filter(_.name.spelled == name)
        .flatMap(section =>
          invocation.query.collect { case (option, folder) if option == section.directory.spelled => folder }
        )
        .headOption
        .fold(directory -> path)(folder => folder -> path.split('/').drop(1).mkString("/"))
    for
      directory <- local(invocation.captures.headOption.toRight("the command needs its directory"))
      _ <- local(files.prepare(directory))
      note <- command(listing, render)
      answer <- exchange.send(
        Invocation(invocation.command, Vector.empty, invocation.query.filterNot(pair => sectionOptions(pair._1)), None)
      )
      decoded <- parsed(answer.body)
      entries <- Fields
        .at(decoded, Vector("files"))
        .flatMap(_.asArray)
        .flatMap(_.foldLeft[Option[Vector[(String, String, String)]]](Some(Vector.empty)) { (before, entry) =>
          for
            done <- before
            name <- text(entry, "name")
            record <- text(entry, "record")
            path <- text(entry, "path")
          yield done :+ (name, record, path)
        })
        .toRight(FileProjection.Failure("the server's mirror files cannot be read", Exit.Fault))
        .map(_.filterNot((name, _, _) => skipped(name)))
      pruned <- strings(decoded, "prune")
    yield
      var failed = Vector.empty[String]
      var kept = Vector.empty[String]
      var ledgers = Map.empty[String, MirrorLedger]
      def within(folder: String, relative: String): String = s"${folder.stripSuffix("/")}/$relative"
      def ledger(folder: String): MirrorLedger =
        ledgers.getOrElse(
          folder, {
            val read = files
              .read(within(folder = folder, relative = MirrorLedger.file))
              .fold(_ => MirrorLedger.empty, note => MirrorLedger.parsed(note.text))
            ledgers = ledgers.updated(folder, read)
            read
          }
        )
      entries.zipWithIndex.foreach { case ((name, record, path), position) =>
        console.line(s"${(position + 1).toString}/${entries.size.toString} $path")
        val (folder, relative) = placed(directory, name, path)
        val written = for
          rendered <- exchange.send(Invocation(note, Vector(name, record), Vector.empty, None))
          _ <- local(files.prepare(folder))
          existing = files.read(within(folder = folder, relative = relative)).toOption.map(_.text)
          _ <- ledger(folder).fate(relative = relative, existing = existing, rendered = rendered.body) match
            case MirrorLedger.Fate.Keep =>
              kept = kept :+ within(folder = folder, relative = relative)
              Right(())
            case MirrorLedger.Fate.Replace =>
              local(files.write(directory = folder, relative = relative, text = rendered.body)).map { _ =>
                ledgers = ledgers.updated(folder, ledger(folder).recorded(relative = relative, text = rendered.body))
              }
        yield ()
        written.left.foreach(problem => failed = failed :+ s"$path: ${problem.sentence}")
      }
      val removals = pruned.map { path =>
        ledger(directory).removal(
          path,
          files.read(within(folder = directory, relative = path)).toOption.map(_.text)
        ) match
          case MirrorLedger.Fate.Keep =>
            kept = kept :+ within(folder = directory, relative = path)
            path -> Right(FileAccess.Removal.Absent)
          case MirrorLedger.Fate.Replace =>
            val removal = files.remove(directory = directory, relative = path)
            removal.foreach(_ => ledgers = ledgers.updated(directory, ledger(directory).forgotten(path)))
            path -> removal
      }
      val removed = removals.collect { case (path, Right(FileAccess.Removal.Removed)) => path }
      removals.foreach {
        case (path, Left(sentence)) => failed = failed :+ s"$path: $sentence"
        case (_, Right(_))          => ()
      }
      ledgers.foreach { (folder, recorded) =>
        files
          .write(directory = folder, relative = MirrorLedger.file, text = recorded.written)
          .left
          .foreach(sentence => failed = failed :+ s"${MirrorLedger.file}: $sentence")
      }
      console.line(
        s"exported ${(entries.size - failed.size - kept.size).max(0).toString} note(s) to $directory, " +
          s"kept ${kept.size.toString} edited here, failed ${failed.size.toString}"
      )
      if removed.nonEmpty then
        console.line(s"removed ${removed.size.toString} note(s) of old names: ${removed.mkString(", ")}")
      if kept.nonEmpty then
        console.problem(
          s"kept ${kept.size.toString} note(s) that differ from what the last export wrote, unchanged: " +
            "seed or move each one, then export again"
        )
      kept.take(10).foreach(path => console.problem(s"  ~ $path"))
      failed.take(10).foreach(problem => console.problem(s"  ! $problem"))
      if failed.isEmpty && kept.isEmpty then Exit.Done else Exit.Refused

object FileProjection:
  final case class Failure(sentence: String, exit: Exit)

  trait Exchange extends TransferProjection.Exchange:
    def send(invocation: Invocation): Either[Failure, Transport.Answer]
    def show(invocation: Invocation): Exit
