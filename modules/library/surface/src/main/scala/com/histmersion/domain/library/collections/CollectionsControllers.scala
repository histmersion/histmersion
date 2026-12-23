package com.histmersion
package domain.library.collections

import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.acquisition.{Discovered, Ingested}
import api.library.collections.{Archive, Collection as Wire}
import api.library.sources.Source as WireSource
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers}
import domain.library.acquisition.Acquiring
import domain.library.collections.Collection.Audit
import domain.library.ingest.{Ingest, Upload}
import domain.library.sources.{Patch, Source, SourceService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.caps.SharedCapability

final class CollectionsControllers(collections: Collections, sources: SourceService, answers: Answers)
    extends SharedCapability:
  import CollectionsControllers.*

  def list: Either[Problems, Vector[Wire.Info]] = collections.list.map(_.map(info))

  def audit(name: Wire.Name): Either[Problems, Wire.Audit] =
    collections.audit(Collection.Name.lift.carried(name)).map(audited)

  def auditLocal(snapshot: Wire.Snapshot): Either[Problems, Wire.Audit] =
    collections.auditItems(snapshot.items.map(provided)).map(audited)

  def receive(
      asked: Wire.Receive
  )(using Granted.LibraryWrite)(using creator: Creator): Either[Problems, Wire.Imported] =
    for
      citekey <- asked.citekey.fold[Either[Problems, Option[Citekey]]](Right(None))(key => parsed(key).map(Some(_)))
      found <- collections.receive(provided(asked.item), citekey, creator)
    yield imported(asked.item.id, found)

  private def provided(item: Wire.Provided): Collection.Item = Collection.Item(
    Collection.Id.lift.carried(item.id),
    Collection.Metadata(
      title = item.metadata.title.map(Collection.Text.lift.carried(_)),
      authors = item.metadata.authors.map(Collection.Text.lift.carried(_)),
      published = item.metadata.published.map(Collection.Text.lift.carried(_)),
      publisher = item.metadata.publisher.map(Collection.Text.lift.carried(_)),
      description = item.metadata.description.map(Collection.Text.lift.carried(_)),
      tags = item.metadata.tags.map(Collection.Text.lift.carried(_)),
      identifiers = item.metadata.identifiers.map((name, value) =>
        Collection.Text.lift.carried(name) -> Collection.Text.lift.carried(value)
      )
    ),
    item.formats.map(Upload.Extension.lift.carried(_)),
    Vector.empty,
    if item.lendingOnly == Wire.Flag(literal = true) then Collection.Access.LendingOnly else Collection.Access.Open
  )

  private def audited(found: Audit): Wire.Audit =
    Wire.Audit(
      Wire.Count.lift.carried(found.checked),
      found.findings.map { finding =>
        Wire.Finding(
          Wire.Id.lift.carried(finding.id),
          finding.citekeys.map(WireCitekey.lift.carried(_)),
          codes = finding.issues.map(issue => Wire.Text.lift.carried(Text.of(issue.toString))),
          labels = finding.issues.map(label),
          record = record(Collection.Metadata.of(finding.record)),
          item = finding.item.map(item => record(item.metadata)),
          fix = Option
            .when(!finding.issues.contains(Audit.Issue.Missing))(WireCitekey.lift.carried(finding.record.citekey))
        )
      }
    )

  def updateAll(name: Wire.Name, asked: Wire.Apply)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.UpdateAll] =
    collections.updateAll(Collection.Name.lift.carried(name), mode(asked.apply), creator).map { found =>
      Wire.UpdateAll(
        found.map(row =>
          Wire.UpdateRow(
            Wire.Id.lift.carried(row.id),
            row.citekeys.map(WireCitekey.lift.carried(_)),
            state = state(row.state),
            changes = row.changes.map(change =>
              Wire.Change(
                field = Wire.Text.lift.carried(change.name),
                from = Wire.Text.lift.carried(change.before),
                to = Wire.Text.lift.carried(change.after)
              )
            ),
            problems = row.problems.map(answers.wire)
          )
        ),
        flag(mode(asked.apply) == Collection.Mode.Apply)
      )
    }
  def info(name: Wire.Name): Either[Problems, Wire.Info] =
    collections.info(Collection.Name.lift.carried(name)).map(info)

  private def info(found: Collection.Info): Wire.Info = Wire.Info(
    name = Wire.Name.lift.carried(found.name),
    title = Wire.Text.lift.carried(found.title),
    description = Wire.Text.lift.carried(found.description),
    capabilities = found.capabilities.toVector
      .sortBy(_.ordinal)
      .map(capability => Wire.Text.lift.carried(Text.of(capability.toString.toLowerCase(Locale.ROOT)))),
    reachable = flag(found.problems.isEmpty),
    problems = found.problems.map(answers.wire)
  )

  def search(
      asked: (Wire.Name, Option[Wire.Text], Option[Wire.Limit], Option[Wire.Flag])
  ): Either[Problems, Wire.Search] =
    collections
      .search(
        Collection.Name.lift.carried(asked._1),
        Collection.Query(asked._2.map(Collection.Text.lift.carried(_)), asked._3.map(Collection.Limit.lift.carried(_))),
        if asked._4.contains(Wire.Flag(literal = true)) then Collections.Unlinked.Unlinked else Collections.Unlinked.All
      )
      .map(found => Wire.Search(found.entries.map(entry), Wire.Count.lift.carried(found.total)))

  def imported(name: Wire.Name, asked: Wire.Import)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.Imported] =
    for
      citekey <- asked.citekey.fold[Either[Problems, Option[Citekey]]](Right(None))(key => parsed(key).map(Some(_)))
      found <- collections.importItem(
        Collection.Name.lift.carried(name),
        Collection.Import(
          Collection.Id.lift.carried(asked.id),
          citekey,
          asked.format.map(Upload.Extension.lift.carried(_)),
          if asked.convert.contains(Wire.Flag(literal = false)) then Collection.Mode.Preview else Collection.Mode.Apply,
          asked.acquireItem.map(Ingest.Item.lift.carried(_))
        ),
        creator
      )
    yield imported(asked.id, found)

  private def imported(id: Wire.Id, found: Collections.Imported): Wire.Imported = Wire.Imported(
    WireCitekey.lift.carried(found.source.citekey),
    id,
    Wire.Text.lift.carried(found.source.title),
    found.previous.map(Wire.Id.lift.carried(_)),
    found.job.map(job => Wire.Text.lift.carried(Text.of(job.id.shown))),
    found.problems.map(answers.wire)
  )

  def link(name: Wire.Name, asked: Wire.Link)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.Linked] =
    parsed(asked.citekey)
      .flatMap(key =>
        collections.link(Collection.Name.lift.carried(name), key, Collection.Id.lift.carried(asked.id), creator)
      )
      .map(source =>
        Wire.Linked(WireCitekey.lift.carried(source.citekey), asked.id, Wire.Text.lift.carried(source.title))
      )

  def push(name: Wire.Name, asked: Wire.Push)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.Pushed] =
    asked.file
      .map(_ => NonEmptyVector.one(Collection.Problem.HostFile(Collection.Name.lift.carried(name))))
      .toLeft(())
      .flatMap(_ => parsed(asked.citekey))
      .flatMap(key =>
        collections.push(
          Collection.Name.lift.carried(name),
          key,
          if asked.replace.contains(Wire.Flag(literal = true)) then Collections.Push.Replace else Collections.Push.Add,
          creator
        )
      )
      .map(found =>
        Wire.Pushed(
          WireCitekey.lift.carried(found.source.citekey),
          Wire.Id.lift.carried(found.id),
          Wire.Text.lift.carried(found.source.title),
          found.replaced.map(Wire.Text.lift.carried(_))
        )
      )

  def update(name: Wire.Name, asked: Wire.Update)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.Updated] =
    parsed(asked.citekey)
      .flatMap(key => collections.update(Collection.Name.lift.carried(name), key, creator))
      .map(found =>
        Wire.Updated(
          WireCitekey.lift.carried(found.source.citekey),
          Wire.Id.lift.carried(found.id),
          found.changes.map(change => Wire.Text.lift.carried(change.name)),
          Wire.Text.lift.carried(found.source.title)
        )
      )

  def set(name: Wire.Name, asked: Wire.SetFields)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.SetDone] =
    collections
      .set(
        Collection.Name.lift.carried(name),
        Collection.Id.lift.carried(asked.id),
        asked.fields.map(field =>
          Collection
            .Field(name = Collection.Text.lift.carried(field.name), value = Collection.Text.lift.carried(field.value))
        ),
        creator
      )
      .map(_ => Wire.SetDone(asked.id, asked.fields.map(_.name)))

  def gaps(name: Wire.Name, limit: Option[Wire.Limit]): Either[Problems, Wire.Gaps] =
    collections.gaps(Collection.Name.lift.carried(name), limit.map(Collection.Limit.lift.carried(_))).map(gaps)

  def pending(limit: Option[Wire.Limit]): Either[Problems, Wire.Export.Listed] =
    collections
      .pending(limit.map(Collection.Limit.lift.carried(_)))
      .map(found =>
        Wire.Export
          .Listed(count(found), found.map(row => exported(row.source, Some(flag(row.original.isDefined)), row.isbn)))
      )

  private def gaps(found: Vector[Collections.Gap]): Wire.Gaps =
    val counted = found.filter(_.original.isDefined)
    Wire.Gaps(
      count = count(counted),
      uncounted = count(found.filter(_.original.isEmpty)),
      total = count(found),
      gaps = found.map(gap)
    )

  private def gap(found: Collections.Gap): Wire.Gap = metadata(found.source, flag(found.original.isDefined))
    .modify(_.isbn)
    .setTo(found.isbn.map(Wire.Text.lift.carried(_)))

  def meta(citekey: WireCitekey): Either[Problems, Wire.Export] =
    for
      key <- parsed(citekey)
      source <- sources.get(key)
      isbn <- sources.isbn(source.citekey)
    yield exported(source, None, isbn)

  def recorded(
      asked: Wire.CalibrePush
  )(using Granted.LibraryWrite)(using creator: Creator): Either[Problems, Wire.Recorded] =
    parsed(asked.citekey)
      .flatMap(key =>
        sources.patch(
          key,
          Patch.empty.modify(_.metadata.calibre).setTo(Some(Source.CalibreId.lift.carried(asked.calibreId))),
          creator
        )
      )
      .map(source =>
        Wire.Recorded(
          WireCitekey.lift.carried(source.citekey),
          WireSource.CalibreId.lift.carried(source.calibre.getOrElse(Source.CalibreId.lift.carried(asked.calibreId))),
          Wire.Flag(literal = true)
        )
      )

  def sync(name: Wire.Name, asked: Wire.Apply)(using
      Granted.LibraryWrite
  )(using creator: Creator): Either[Problems, Wire.Sync] =
    collections
      .sync(
        Collection.Name.lift.carried(name),
        asked.limit.map(Collection.Limit.lift.carried(_)),
        mode(asked.apply),
        creator
      )
      .map(found =>
        Wire.Sync(
          gaps(found.gaps),
          flag(found.mode == Collection.Mode.Apply),
          found.pushes.map(pushed =>
            Wire.Sync.Push(
              WireCitekey.lift.carried(pushed.citekey),
              pushed.result.toOption.map(value => Wire.Id.lift.carried(value.id)),
              pushed.result.left.toOption.toVector.flatMap(_.toVector).map(answers.wire)
            )
          )
        )
      )

  def archiveSearch(query: Wire.Text, limit: Option[Wire.Limit]): Either[Problems, Archive.Search] =
    collections
      .search(
        Collection.Name.archive,
        Collection.Query(Some(Collection.Text.lift.carried(query)), limit.map(Collection.Limit.lift.carried(_))),
        Collections.Unlinked.All
      )
      .map(found => Archive.Search(Wire.Count.lift.carried(found.total), found.entries.map(archive), query))

  def archiveInfo(id: Wire.Id): Either[Problems, Archive.Item] =
    collections.item(Collection.Name.archive, Collection.Id.lift.carried(id)).map(archive)

  def archiveImport(
      asked: Archive.Import
  )(using Granted.LibraryWrite)(using creator: Creator): Either[Problems, Ingested] =
    for
      citekey <- asked.citekey.fold[Either[Problems, Option[Citekey]]](Right(None))(key => parsed(key).map(Some(_)))
      found <- collections.importItem(
        Collection.Name.archive,
        Collection.Import(
          Collection.Id.lift.carried(asked.id),
          citekey,
          asked.format.map(Upload.Extension.lift.carried(_)),
          Collection.Mode.Apply
        ),
        creator
      )
      _ <- NonEmptyVector.from(found.problems).toLeft(())
    yield archiveReport(found)

object CollectionsControllers:
  private def archiveReport(found: Collections.Imported): Ingested =
    val source = found.source
    val created = found.created == Acquiring.Created.New
    val metadata = s"${source.title.shown}${source.year.fold("")(year => s" (${year.rawValue})")}"
    val fetched = found.file.fold("no original")(file =>
      s"archive.org: ${file.upload.bytes.size.shown} bytes (${file.url
          .fold(file.upload.name.shown)(url => url.shown.split('/').lastOption.fold(file.upload.name.shown)(identity))})"
    )
    val stored =
      (if created then "created source from metadata" else "source already exists; metadata updated") + found.job.fold(
        ""
      )(job => s"; queued OCR job ${job.id.shown} — poll `job_status`")
    Ingested(
      assessment = None,
      citekey = Discovered.Citekey.lift.carried(source.citekey),
      created = if created then Ingested.Created(literal = true) else Ingested.Created(literal = false),
      doi = source.doi.map(Discovered.Doi.lift.carried(_)),
      dropIn = None,
      edgesAdded = Discovered.Count(0),
      pdf = found.file.map(file =>
        Ingested
          .Pdf(Ingested.Bytes.lift.carried(file.upload.bytes.size), Discovered.Text.lift.carried(file.provenance), None)
      ),
      steps = Vector(
        Ingested.Step(
          detail = Discovered.Text.lift.carried(Text.of(metadata)),
          ok = Ingested.Ok(literal = true),
          step = Discovered.Text("metadata")
        ),
        Ingested.Step(
          detail = Discovered.Text.lift.carried(Text.of(fetched)),
          ok = Ingested.Ok(literal = true),
          step = Discovered.Text("fetch")
        ),
        Ingested.Step(
          detail = Discovered.Text.lift.carried(Text.of(stored)),
          ok = Ingested.Ok(literal = true),
          step = Discovered.Text("store")
        )
      ),
      title = Some(Discovered.Text.lift.carried(source.title))
    )

  private def exported(source: Source, stored: Option[Wire.Flag], isbn: Option[Source.Isbn]): Wire.Export =
    val row = metadata(source, Wire.Flag(literal = false))
    Wire.Export(
      row.citekey,
      row.title,
      row.authors,
      row.year,
      row.doi,
      isbn.map(Wire.Text.lift.carried(_)),
      row.venue,
      row.topics,
      row.summary,
      row.provenance,
      row.calibreId,
      stored
    )
  private def label(issue: Audit.Issue): Wire.Text = issue match
    case Audit.Issue.Missing => Wire.Text("no such Calibre entry")
    case Audit.Issue.Junk    => Wire.Text("Calibre's title or author is blank, Unknown or scraped")
    case Audit.Issue.Title   => Wire.Text("titles differ")
    case Audit.Issue.Authors => Wire.Text("no author in common")
    case Audit.Issue.Year    => Wire.Text("years differ")

  private def state(state: Collections.UpdateState): Wire.Text = state match
    case Collections.UpdateState.WouldChange => Wire.Text("would-change")
    case Collections.UpdateState.Updated     => Wire.Text("updated")
    case Collections.UpdateState.UpToDate    => Wire.Text("up-to-date")
    case Collections.UpdateState.Shared      => Wire.Text("shared")
    case Collections.UpdateState.Missing     => Wire.Text("missing")
    case Collections.UpdateState.Failed      => Wire.Text("failed")

  private def record(metadata: Collection.Metadata): Wire.Record = Wire.Record(
    metadata.title.fold(Wire.Text(""))(Wire.Text.lift.carried(_)),
    metadata.authors.map(Wire.Text.lift.carried(_)),
    metadata.year.map(WireYear.lift.carried(_))
  )

  private def mode(flag: Option[Wire.Flag]): Collection.Mode =
    if flag.contains(Wire.Flag(literal = true)) then Collection.Mode.Apply else Collection.Mode.Preview
  private def flag(value: Boolean): Wire.Flag = if value then Wire.Flag(literal = true) else Wire.Flag(literal = false)
  private def count[A](items: Vector[A]): Wire.Count = Wire.Count.lift.carried(Collection.Size.count(items))
  private def parsed(key: WireCitekey): Either[Problems, Citekey] = Citekey.lift
    .parsed(key)
    .left
    .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))

  private def entry(item: Collection.Item): Wire.Entry = Wire.Entry(
    id = Wire.Id.lift.carried(item.id),
    title = item.metadata.title.fold(Wire.Text(""))(Wire.Text.lift.carried(_)),
    authors = item.metadata.authors.map(Wire.Text.lift.carried(_)),
    year = item.metadata.year.map(WireYear.lift.carried(_)),
    publisher = item.metadata.publisher.map(Wire.Text.lift.carried(_)),
    tags = item.metadata.tags.map(Wire.Text.lift.carried(_)),
    identifiers =
      item.metadata.identifiers.map((name, value) => Wire.Text.lift.carried(name) -> Wire.Text.lift.carried(value)),
    formats = item.formats.map(Wire.Text.lift.carried(_))
  )

  private def metadata(source: Source, stored: Wire.Flag): Wire.Gap = Wire.Gap(
    citekey = WireCitekey.lift.carried(source.citekey),
    title = WireSource.Title.lift.carried(source.title),
    authors = source.authors.map(WireSource.Author.lift.carried(_)),
    year = source.year.map(WireYear.lift.carried(_)),
    doi = source.doi.map(WireSource.Doi.lift.carried(_)),
    isbn = None,
    venue = source.venue.map(WireSource.Venue.lift.carried(_)),
    topics = source.topics.map(WireSource.Topic.lift.carried(_)),
    summary = source.summary.map(WireSource.Summary.lift.carried(_)),
    provenance = source.provenance.map(WireSource.Provenance.lift.carried(_)),
    calibreId = source.calibre.map(WireSource.CalibreId.lift.carried(_)),
    storedOriginal = stored,
    original = if stored == Wire.Flag(literal = true) then Wire.Text("stored") else Wire.Text("none"),
    counted = stored
  )

  private def archive(item: Collection.Item): Archive.Item = Archive.Item(
    identifier = Wire.Id.lift.carried(item.id),
    title = item.metadata.title.map(Wire.Text.lift.carried(_)),
    creator = item.metadata.authors.map(Wire.Text.lift.carried(_)),
    year = item.metadata.year.map(WireYear.lift.carried(_)),
    publisher = item.metadata.publisher.map(Wire.Text.lift.carried(_)),
    description = item.metadata.description.map(Wire.Text.lift.carried(_)),
    lendingOnly = flag(item.access == Collection.Access.LendingOnly),
    files = item.files.map(file =>
      Archive.File(
        Wire.Text.lift.carried(file.name),
        file.format.map(Wire.Text.lift.carried(_)),
        Archive.Megabytes.lift.carried(Collection.Size.megabytes(file.bytes))
      )
    )
  )

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[CollectionsControllers] def of(text: String): Text = carry(text)
