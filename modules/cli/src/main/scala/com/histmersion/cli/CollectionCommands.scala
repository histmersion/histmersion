package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled
import kernel.boundary.text.Show.shown

package cli {

  import api.kernel.operation.{Command, Requires}
  import api.kernel.problem.Problem as WireProblem
  import api.kernel.time.Year
  import api.library.collections.{Collection, CollectionsOperations}
  import api.library.sources.Source
  import cli.kernel.{Exit, Fields, FileAccess, Invocation, Shell}
  import domain.kernel.problem.{Outcome, Problems}
  import domain.kernel.time.Year as KernelYear
  import plugin.api.{Registry, SourceCollection, SourceFetcher, Text}
  import util.console.Console
  import util.plugins.guard.CollectionCall

  import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
  import hearth.kindlings.optics.syntax.*

  import java.util.Locale

  import scala.annotation.tailrec

  final class CollectionCommands(
      providers: CollectionProviders,
      server: CollectionServer,
      files: FileAccess = FileAccess.unavailable
  ):
    private def call(name: Collection.Name): Either[CollectionServer.Failure, CollectionCall] =
      providers
        .collection(Registry.Id.lift.rewrapped(name))
        .toRight(CollectionServer.Failure(Exit.NotFound, s"no local collection '${name.spelled}' is enabled"))

    def info(name: Collection.Name): Either[CollectionServer.Failure, Collection.Info] =
      for
        collection <- call(name)
        options <- collection.options.left.map(CollectionCommands.failed)
        reached = collection.reach
      yield Collection.Info(
        name,
        Collection.Text.lift.rewrapped(options.title),
        Collection.Text.lift.rewrapped(options.description),
        options.capabilities.toVector
          .sortBy(_.ordinal)
          .map(value =>
            Collection.Text.lift.rewrapped(SourceCollection.Text.of(value.toString.toLowerCase(Locale.ROOT)))
          ),
        (if reached.isRight then Collection.Flag(literal = true) else Collection.Flag(literal = false)),
        reached.left.toOption.toVector.map(problems => CollectionCommands.problem(CollectionCommands.failed(problems)))
      )

    def search(
        name: Collection.Name,
        query: Option[Collection.Text],
        limit: Option[Collection.Limit]
    ): Either[CollectionServer.Failure, Collection.Search] =
      for
        collection <- call(name)
        found <- collection
          .search(
            SourceCollection.Query(
              query.map(SourceCollection.Text.lift.rewrapped(_)),
              limit.map(SourceCollection.Limit.lift.rewrapped(_))
            )
          )
          .left
          .map(CollectionCommands.failed)
      yield Collection.Search(
        found.map(CollectionCommands.entry),
        Collection.Count.lift.rewrapped(SourceCollection.Size.of(found.size.toLong))
      )

    def push(name: Collection.Name, asked: Collection.Push): Either[CollectionServer.Failure, Collection.Pushed] =
      for
        collection <- call(name)
        options <- collection.options.left.map(CollectionCommands.failed)
        replace = asked.replace.contains(Collection.Flag(literal = true))
        capability = if replace then SourceCollection.Capability.Replace else SourceCollection.Capability.Add
        _ <- Either.cond(
          options.capabilities.contains(capability),
          (),
          CollectionServer.Failure(Exit.Refused, "the local collection is read-only")
        )
        metadata <- server.metadata(asked.citekey)
        file <- asked.file.fold(server.original(asked.citekey))(path => CollectionCommands.local(files, path.spelled))
        id <-
          if replace then
            for
              id <- metadata.calibreId.toRight(
                CollectionServer.Failure(Exit.Usage, "the source has no linked collection entry")
              )
              _ <- collection.replace(SourceCollection.Id.lift.rewrapped(id), file).left.map(CollectionCommands.failed)
            yield SourceCollection.Id.lift.rewrapped(id)
          else collection.add(CollectionCommands.metadata(metadata), file).left.map(CollectionCommands.failed)
        _ <-
          if replace then Right(())
          else server.pushed(Collection.CalibrePush(asked.citekey, Source.CalibreId.lift.rewrapped(id))).map(_ => ())
      yield Collection.Pushed(
        asked.citekey,
        Collection.Id.lift.rewrapped(id),
        Collection.Text.lift.rewrapped(metadata.title),
        Option.when(replace)(Collection.Text.lift.rewrapped(file.extension))
      )

    def update(name: Collection.Name, asked: Collection.Update): Either[CollectionServer.Failure, Collection.Updated] =
      for
        collection <- call(name)
        metadata <- server.metadata(asked.citekey)
        id <- metadata.calibreId.toRight(
          CollectionServer.Failure(Exit.Usage, "the source has no linked collection entry")
        )
        changes <- collection
          .update(SourceCollection.Id.lift.rewrapped(id), CollectionCommands.metadata(metadata))
          .left
          .map(CollectionCommands.failed)
      yield Collection.Updated(
        asked.citekey,
        Collection.Id.lift.rewrapped(id),
        changes.map(change => Collection.Text.lift.rewrapped(change.name)),
        Collection.Text.lift.rewrapped(metadata.title)
      )

    def link(name: Collection.Name, asked: Collection.Link): Either[CollectionServer.Failure, Collection.Linked] =
      for
        collection <- call(name)
        item <- collection.item(SourceCollection.Id.lift.rewrapped(asked.id)).left.map(CollectionCommands.failed)
        found <- item.toRight(CollectionServer.Failure(Exit.NotFound, "the collection has no such entry"))
        _ <- server.pushed(Collection.CalibrePush(asked.citekey, Source.CalibreId.lift.rewrapped(found.id)))
      yield Collection.Linked(
        asked.citekey,
        asked.id,
        found.metadata.title.fold(Collection.Text(""))(Collection.Text.lift.rewrapped(_))
      )

    def set(name: Collection.Name, asked: Collection.SetFields): Either[CollectionServer.Failure, Collection.SetDone] =
      for
        collection <- call(name)
        _ <- collection
          .set(
            SourceCollection.Id.lift.rewrapped(asked.id),
            asked.fields.map(field =>
              SourceCollection.Field(
                SourceCollection.Name.lift.rewrapped(field.name),
                SourceCollection.Value.lift.rewrapped(field.value)
              )
            )
          )
          .left
          .map(CollectionCommands.failed)
      yield Collection.SetDone(asked.id, asked.fields.map(_.name))

    def imported(
        name: Collection.Name,
        asked: Collection.Import
    ): Either[CollectionServer.Failure, Collection.Imported] =
      for
        collection <- call(name)
        found <- collection.item(SourceCollection.Id.lift.rewrapped(asked.id)).left.map(CollectionCommands.failed)
        item <- found.toRight(CollectionServer.Failure(Exit.NotFound, "the collection has no such entry"))
        received <- server.receive(Collection.Receive(CollectionCommands.provided(item), asked.citekey))
      yield
        if asked.convert.contains(Collection.Flag(literal = false)) then received
        else
          val conversion = for
            file <- collection
              .original(item.id, asked.format.map(SourceFetcher.File.Extension.lift.rewrapped(_)))
              .left
              .map(CollectionCommands.failed)
            job <- server.upload(received.citekey, file, asked.acquireItem)
          yield job
          conversion match
            case Right(job) =>
              received
                .modify(_.job)
                .setTo(Some(Collection.Text.lift.rewrapped(SourceCollection.Text.of(job.jobId.shown))))
            case Left(failure) => received.modify(_.jobError).setTo(Vector(CollectionCommands.problem(failure)))

    def audit(name: Collection.Name): Either[CollectionServer.Failure, Collection.Audit] =
      for
        collection <- call(name)
        items <- collection.search(SourceCollection.Query(None, None)).left.map(CollectionCommands.failed)
        result <- server.audit(Collection.Snapshot(items.map(CollectionCommands.provided)))
      yield result

    def updateAll(
        name: Collection.Name,
        asked: Collection.Apply
    ): Either[CollectionServer.Failure, Collection.UpdateAll] =
      for
        collection <- call(name)
        records <- server.records
        groups = records
          .flatMap(record => record.calibreId.map(id => CollectionCommands.linkedId(id) -> record))
          .groupMap(_._1)(_._2)
          .toVector
          .sortBy(_._1.toIntOption.getOrElse(0))
        proposed = groups.collect { case (id, Vector(record)) =>
          SourceCollection.Proposed(SourceCollection.Id.of(id), CollectionCommands.metadata(record))
        }
        apply = asked.apply.contains(Collection.Flag(literal = true))
        results <-
          if proposed.isEmpty then Right(Vector.empty)
          else
            collection
              .updateAll(proposed, if apply then SourceCollection.Mode.Apply else SourceCollection.Mode.Preview)
              .left
              .map(CollectionCommands.failed)
      yield Collection.UpdateAll(
        groups.map { (id, records) =>
          val keys = records.map(_.citekey).sortBy(_.spelled)
          val found = results.find(_.id.plain == id)
          if records.size > 1 then
            Collection.UpdateRow(
              Collection.Id.lift.rewrapped(SourceCollection.Id.of(id)),
              keys,
              Collection.Text("shared"),
              Vector.empty,
              Vector.empty
            )
          else
            found.map(_.changes) match
              case Some(Right(changes)) =>
                Collection.UpdateRow(
                  Collection.Id.lift.rewrapped(SourceCollection.Id.of(id)),
                  keys,
                  if changes.isEmpty then Collection.Text("up-to-date")
                  else if apply then Collection.Text("updated")
                  else Collection.Text("would-change"),
                  changes.map(change =>
                    Collection.Change(
                      Collection.Text.lift.rewrapped(change.name),
                      from = Collection.Text.lift.rewrapped(change.before),
                      to = Collection.Text.lift.rewrapped(change.after)
                    )
                  ),
                  Vector.empty
                )
              case result =>
                val failure = result
                  .collect { case Left(problems) => CollectionCommands.failed(problems) }
                  .getOrElse(CollectionServer.Failure(Exit.NotFound, "the collection has no such entry"))
                Collection.UpdateRow(
                  Collection.Id.lift.rewrapped(SourceCollection.Id.of(id)),
                  keys,
                  if failure.exit == Exit.NotFound then Collection.Text("missing") else Collection.Text("failed"),
                  Vector.empty,
                  Vector(CollectionCommands.problem(failure))
                )
        },
        if apply then Collection.Flag(literal = true) else Collection.Flag(literal = false)
      )

    def unlinked(
        name: Collection.Name,
        query: Option[Collection.Text],
        limit: Option[Collection.Limit]
    ): Either[CollectionServer.Failure, Collection.Search] =
      for
        collection <- call(name)
        _ <- Either.cond(
          limit.forall(value => SourceCollection.Limit.lift.rewrapped(value).plain > 0),
          (),
          CollectionServer.Failure(Exit.Usage, "limit must be positive")
        )
        records <- server.records
        ids = records.flatMap(_.calibreId.map(CollectionCommands.linkedId)).toSet
        items <- collection
          .search(SourceCollection.Query(query.map(SourceCollection.Text.lift.rewrapped(_)), None))
          .left
          .map(CollectionCommands.failed)
        unmatched = items.filterNot(item => ids.contains(item.id.plain))
        maximum = limit.fold(20)(value => SourceCollection.Limit.lift.rewrapped(value).plain)
      yield Collection.Search(
        unmatched.take(maximum).map(CollectionCommands.entry),
        CollectionCommands.count(unmatched.size)
      )

    def gaps(
        name: Collection.Name,
        limit: Option[Collection.Limit]
    ): Either[CollectionServer.Failure, Collection.Gaps] =
      for
        _ <- call(name)
        found <- server.gaps(limit)
        rows = found.gaps.map(CollectionCommands.gap)
        counted = rows.count(_.counted == Collection.Flag(literal = true))
      yield Collection.Gaps(
        count = CollectionCommands.count(counted),
        uncounted = CollectionCommands.count(rows.size - counted),
        total = CollectionCommands.count(rows.size),
        rows
      )

    def sync(name: Collection.Name, asked: Collection.Apply): Either[CollectionServer.Failure, Collection.Sync] =
      gaps(name, asked.limit).map { found =>
        val apply = asked.apply.contains(Collection.Flag(literal = true))
        val pushed = if !apply then Vector.empty
        else
          found.gaps.filter(_.counted == Collection.Flag(literal = true)).map { row =>
            push(name, Collection.Push(row.citekey, None, None)) match
              case Right(result) => Collection.Sync.Push(row.citekey, Some(result.id), Vector.empty)
              case Left(failure) => Collection.Sync.Push(row.citekey, None, Vector(CollectionCommands.problem(failure)))
          }
        Collection.Sync(
          found,
          if apply then Collection.Flag(literal = true) else Collection.Flag(literal = false),
          pushed
        )
      }

    def run(options: Shell.Options)(using console: Console): Exit =
      val rest = options.rest
      val arguments = if rest.take(3) == Vector("library", "local", "list") then
        Vector("library", "list") ++ rest.drop(3)
      else rest.take(1) ++ rest.slice(2, 3) ++ rest.slice(1, 2) ++ rest.drop(3)
      val commands = Vector(
        CollectionsOperations.command(CollectionsOperations.List),
        CollectionsOperations.command(CollectionsOperations.Info),
        CollectionsOperations.command(CollectionsOperations.Search),
        CollectionsOperations.command(CollectionsOperations.Push),
        CollectionsOperations.command(CollectionsOperations.Update),
        CollectionsOperations.command(CollectionsOperations.Link),
        CollectionsOperations.command(CollectionsOperations.SetFields),
        CollectionsOperations.command(CollectionsOperations.Import),
        CollectionsOperations.command(CollectionsOperations.Audit),
        CollectionsOperations.command(CollectionsOperations.UpdateAll),
        CollectionsOperations.command(CollectionsOperations.Gaps),
        CollectionsOperations.command(CollectionsOperations.Sync)
      )
      if options.help == Shell.Asked.Yes then
        console.line("library local list")
        commands.filterNot(_.words == CollectionsOperations.words(CollectionsOperations.List)).foreach { command =>
          val verb = command.words.drop(1).map(_.spelled).mkString(" ")
          console.line(Shell.usage(command).replace(s"library $verb <name>", s"library <name> $verb"))
        }
        Exit.Done
      else
        Invocation.of(Command.Listing(commands), arguments) match
          case Left(problems) =>
            problems.foreach(problem => console.problem(problem.sentence))
            Exit.Usage
          case Right(invocation) => dispatch(invocation, options.json)

    private def dispatch(invocation: Invocation, json: Shell.Asked)(using console: Console): Exit =
      val words = invocation.command.words
      if words == CollectionsOperations.words(CollectionsOperations.List) then
        val result =
          providers.names.foldLeft[Either[CollectionServer.Failure, Vector[Collection.Info]]](Right(Vector.empty))(
            (previous, name) =>
              for
                entries <- previous
                next <- info(Collection.Name.lift.rewrapped(name))
              yield entries :+ next
          )
        result match
          case Left(failure) =>
            console.problem(failure.sentence)
            failure.exit
          case Right(entries) =>
            console.line(if json == Shell.Asked.Yes then writeToString(Collection.Listed(entries))
            else CollectionsOperations.markdown(CollectionsOperations.List, (), entries).spelled)
            Exit.Done
      else if words == CollectionsOperations.words(CollectionsOperations.Info) then
        execute(CollectionsOperations.Info, invocation, json)(info)
      else if words == CollectionsOperations.words(CollectionsOperations.Search) then
        execute(CollectionsOperations.Search, invocation, json) { (name, query, limit, unlinked) =>
          if unlinked.contains(Collection.Flag(literal = true)) then this.unlinked(name, query, limit)
          else search(name, query, limit)
        }
      else if words == CollectionsOperations.words(CollectionsOperations.Push) then
        execute(CollectionsOperations.Push, invocation, json)(push.tupled)
      else if words == CollectionsOperations.words(CollectionsOperations.Update) then
        execute(CollectionsOperations.Update, invocation, json)(update.tupled)
      else if words == CollectionsOperations.words(CollectionsOperations.Link) then
        execute(CollectionsOperations.Link, invocation, json)(link.tupled)
      else if words == CollectionsOperations.words(CollectionsOperations.Gaps) then
        execute(CollectionsOperations.Gaps, invocation, json)(gaps.tupled)
      else if words == CollectionsOperations.words(CollectionsOperations.Sync) then
        execute(CollectionsOperations.Sync, invocation, json)(sync.tupled)
      else if words == CollectionsOperations.words(CollectionsOperations.Import) then
        execute(CollectionsOperations.Import, invocation, json)(imported.tupled)
      else if words == CollectionsOperations.words(CollectionsOperations.Audit) then
        execute(CollectionsOperations.Audit, invocation, json)(audit)
      else if words == CollectionsOperations.words(CollectionsOperations.UpdateAll) then
        execute(CollectionsOperations.UpdateAll, invocation, json)(updateAll.tupled)
      else execute(CollectionsOperations.SetFields, invocation, json)(set.tupled)

    private def execute[I, O: JsonValueCodec](
        declared: CollectionsOperations[I, O] & Requires[?],
        invocation: Invocation,
        json: Shell.Asked
    )(
        work: I => Either[CollectionServer.Failure, O]
    )(using console: Console): Exit =
      Fields
        .projected(invocation, FileAccess.unavailable)
        .toOption
        .flatMap(_.asked.input(CollectionsOperations.operation(declared))) match
        case None =>
          console.problem("the local collection arguments cannot be read")
          Exit.Usage
        case Some(input) =>
          work(input) match
            case Left(failure) =>
              console.problem(failure.sentence)
              failure.exit
            case Right(answer) =>
              console.line(if json == Shell.Asked.Yes then writeToString(answer)
              else CollectionsOperations.markdown(declared, input, answer).spelled)
              Exit.Done

  object CollectionCommands:
    private def local(files: FileAccess, path: String): Either[CollectionServer.Failure, SourceFetcher.File] =
      val extension = path.drop(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) match
        case "pdf" | "epub" | "djvu" | "mobi" | "azw3" => path.drop(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)
        case _                                         => "pdf"
      files
        .source(path) { source =>
          @tailrec def drained(read: Vector[Byte]): Either[String, Vector[Byte]] =
            source.next() match
              case Left(reason)       => Left(reason)
              case Right(Some(chunk)) => drained(read ++ chunk)
              case Right(None)        => Right(read)
          drained(Vector.empty)
        }
        .left
        .map(reason => CollectionServer.Failure(Exit.Usage, reason))
        .flatMap(read =>
          Either.cond(
            read.nonEmpty,
            SourceFetcher.File(
              SourceFetcher.File.Source("local"),
              None,
              SourceFetcher.File.Bytes.of(Text.bytes(read)),
              SourceFetcher.File.Extension.of(extension),
              None
            ),
            CollectionServer.Failure(Exit.Usage, s"the file is empty: $path")
          )
        )

    private def linkedId(id: Source.CalibreId): String =
      val text = id.spelled.trim
      text.toLongOption.fold(text)(_.toString)
    private def provided(item: SourceCollection.Item): Collection.Provided = Collection.Provided(
      Collection.Id.lift.rewrapped(item.id),
      Collection.Metadata(
        title = item.metadata.title.map(Collection.Text.lift.rewrapped(_)),
        authors = item.metadata.authors.map(Collection.Text.lift.rewrapped(_)),
        published = item.metadata.published.map(Collection.Text.lift.rewrapped(_)),
        publisher = item.metadata.publisher.map(Collection.Text.lift.rewrapped(_)),
        description = item.metadata.description.map(Collection.Text.lift.rewrapped(_)),
        tags = item.metadata.tags.map(Collection.Text.lift.rewrapped(_)),
        identifiers = item.metadata.identifiers.map((name, value) =>
          Collection.Text.lift.rewrapped(name) -> Collection.Text.lift.rewrapped(value)
        )
      ),
      item.formats.map(Collection.Text.lift.rewrapped(_)),
      if item.access == SourceCollection.Access.LendingOnly then Collection.Flag(literal = true)
      else Collection.Flag(literal = false)
    )
    private def count(size: Int): Collection.Count =
      Collection.Count.lift.rewrapped(SourceCollection.Size.of(size.toLong))

    private def problem(failure: CollectionServer.Failure): WireProblem = WireProblem(
      WireProblem.Group("collection"),
      WireProblem.Case("Local"),
      WireProblem.Text.lift.rewrapped(SourceCollection.Text.of(failure.sentence))
    )

    private def gap(row: Collection.Export): Collection.Gap =
      val stored = row.storedOriginal.getOrElse(Collection.Flag(literal = false))
      Collection.Gap(
        row.citekey,
        row.title,
        row.authors,
        row.year,
        row.doi,
        row.isbn,
        row.venue,
        row.topics,
        row.summary,
        row.provenance,
        row.calibreId,
        storedOriginal = stored,
        if stored == Collection.Flag(literal = true) then Collection.Text("stored") else Collection.Text("none"),
        counted = stored
      )
    def local(arguments: Vector[String]): Boolean = arguments.take(1) == Vector("library") &&
      arguments
        .lift(1)
        .exists(name =>
          !Set(
            "list",
            "info",
            "search",
            "import",
            "link",
            "push",
            "update",
            "set",
            "gaps",
            "sync",
            "audit",
            "update-all"
          ).contains(name)
        ) && arguments.size >= 2

    private def failed(problems: Problems): CollectionServer.Failure =
      val exit = problems.head.outcome match
        case Outcome.Usage       => Exit.Usage
        case Outcome.Refused     => Exit.Refused
        case Outcome.Unreachable => Exit.Unreachable
        case Outcome.NotFound    => Exit.NotFound
        case Outcome.Conflict    => Exit.Conflict
        case Outcome.Unavailable => Exit.Unavailable
        case Outcome.Fault       => Exit.Fault
        case Outcome.Unknown     => Exit.Unknown
      CollectionServer.Failure(exit, problems.toVector.map(_.toString).mkString("; "))

    private def metadata(source: Collection.Export): SourceCollection.Metadata = SourceCollection.Metadata(
      Some(SourceFetcher.Work.Title.lift.rewrapped(source.title)),
      source.authors.map(SourceFetcher.Work.Author.lift.rewrapped(_)),
      published = source.year.map(year => SourceCollection.Value.of(s"${year.shown}-01-01")),
      publisher = source.venue.map(SourceCollection.Value.lift.rewrapped(_)),
      source.summary.map(SourceCollection.Description.lift.rewrapped(_)),
      source.topics.map(SourceCollection.Value.lift.rewrapped(_)),
      source.doi.map(value => SourceCollection.Name("doi") -> SourceCollection.Value.lift.rewrapped(value)).toMap ++
        source.isbn.map(value => SourceCollection.Name("isbn") -> SourceCollection.Value.lift.rewrapped(value)).toMap
    )

    private def entry(item: SourceCollection.Item): Collection.Entry = Collection.Entry(
      Collection.Id.lift.rewrapped(item.id),
      item.metadata.title.fold(Collection.Text(""))(Collection.Text.lift.rewrapped(_)),
      authors = item.metadata.authors.map(Collection.Text.lift.rewrapped(_)),
      item.metadata.published
        .flatMap(value => value.plain.take(4).toLongOption)
        .filter(_ >= 1000L)
        .flatMap(value => KernelYear.fromLong(value).toOption)
        .map(Year.lift.carried(_)),
      item.metadata.publisher.map(Collection.Text.lift.rewrapped(_)),
      tags = item.metadata.tags.map(Collection.Text.lift.rewrapped(_)),
      item.metadata.identifiers.map((name, value) =>
        Collection.Text.lift.rewrapped(name) -> Collection.Text.lift.rewrapped(value)
      ),
      formats = item.formats.map(Collection.Text.lift.rewrapped(_))
    )
}
