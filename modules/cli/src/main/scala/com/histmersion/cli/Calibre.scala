package com.histmersion
package cli
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.sentence

import hearth.kindlings.optics.syntax.*

import com.histmersion.api.Plural
import com.histmersion.api.library.{Acquire, CalibreGap}
import com.histmersion.config.CalibreCliConfig

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import com.histmersion.api.VocabularyCodecs.given
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.api.library.Acquire
import com.histmersion.api.library.CollectionAudit
import com.histmersion.api.library.{CollectionEntry, CollectionGapRow, CollectionGaps, CollectionUpdateRow}
import com.histmersion.util.json.JsonCodec
import java.text.Normalizer
import com.histmersion.api.Api
import com.histmersion.api.Paging
import com.histmersion.api.library.CollectionSync
import com.histmersion.api.library.CollectionFieldValue
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.library.AuthorName
import com.histmersion.api.library.Source
import com.histmersion.api.library.CollectionUpdateAll
import com.histmersion.api.library.CollectionFieldChange
import com.histmersion.api.library.CollectionUpdatedOne
import com.histmersion.lint.{tolerated, LintRule}

final class Calibre(cfg: CalibreCliConfig, shell: Shell = Shell.System):

  private def libArgs = Shell.command("--with-library", cfg.library)

  def guiRunning: Boolean = shell.isRunning(Shell.ProcessMatch("/Applications/calibre.app/Contents/MacOS/calibre"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def metadataDb: Path = Path.of(cfg.library.value, "metadata.db")

  def libraryExists: Boolean = Files.isRegularFile(metadataDb)

  def search(
      query: Api.Search.Text,
      limit: Paging.Limit = Paging.Limit(20)
  ): Either[Problem, List[Calibre.Book]] =
    viaCalibredb(Some(query), limit).orElse(viaSqlite(Some(query), None, limit))

  def all(limit: Paging.Limit = Paging.Limit(1000000)): Either[Problem, List[Calibre.Book]] =
    viaCalibredb(None, limit).orElse(viaSqlite(None, None, limit))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def byId(id: Calibre.Book.Id): Either[Problem, Option[Calibre.Book]] =
    viaCalibredb(Some(Api.Search.Text(shown"id:$id")), Paging.Limit(1))
      .map(_.find(_.id == id))
      .orElse(viaSqlite(None, Some(id), Paging.Limit(1)).map(_.headOption))

  private def viaCalibredb(
      query: Option[Api.Search.Text],
      limit: Paging.Limit
  ): Either[Problem, List[Calibre.Book]] =
    val cmd = Shell.command(cfg.calibredb, "list") ++ libArgs ++
      Shell.command(
        "--for-machine",
        "--fields",
        "id,title,authors,pubdate,publisher,tags,comments,identifiers,formats,cover",
        "--limit",
        limit
      ) ++ query.toList.flatMap(q => Shell.command("--search", q))
    shell.run(cmd).flatMap(Calibre.parseMachineJson)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def viaSqlite(
      query: Option[Api.Search.Text],
      id: Option[Calibre.Book.Id],
      limit: Paging.Limit
  ): Either[Problem, List[Calibre.Book]] =
    val where = id match
      case Some(n) => shown"b.id = $n"
      case None    =>
        val like = Calibre.sqlLiteral("%" + query.fold("")(_.value) + "%")
        s"(b.title LIKE $like OR b.author_sort LIKE $like)"
    val sql = Calibre.sqliteQuery(where, limit)
    shell
      .run(Shell.command(cfg.sqlite, "-readonly", "-json", metadataDb, sql))
      .flatMap(Calibre.parseSqliteJson(_, cfg.library))

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def add(file: Path, meta: Calibre.Push): Either[Problem, Calibre.Book.Id] =
    for
      _ <- Calibre.guard(meta.title, meta.authors)
      _ <- Either.cond(
        !guiRunning,
        (),
        Problem.Unclassified(
          Legacy.Text("the Calibre GUI is running — quit it first (calibredb needs exclusive access to the library)")
        )
      )
      _ <- Either.cond(Files.isRegularFile(file), (), Problem.Unclassified(Legacy.Text(s"no such file: $file")))
      out <- shell.run(addCmd(file, meta))
      id <- Calibre
        .parseAddedId(out)
        .toRight(Problem.Unclassified(Legacy.Text(s"calibredb add did not report a new id: ${out.trim.take(200)}")))
      _ <- setMetadata(id, meta)
    yield id

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def update(
      id: Calibre.Book.Id,
      meta: Calibre.Push
  ): Either[Problem, List[Calibre.Change]] =
    for
      _ <- Calibre.guard(meta.title, Calibre.normaliseAuthors(meta.authors))
      _ <- Either.cond(!guiRunning, (), GuiRunning)
      cur <- byId(id).flatMap(_.toRight(Problem.Unclassified(Legacy.Text(shown"there is no Calibre entry $id"))))
      changes <- Calibre.updatePlan(meta, cur)
      _ <- write(id, changes)
    yield changes

  def updateAll(
      linked: List[LinkedRecord],
      apply: CollectionSync.Request.Apply
  ): Either[Problem, List[UpdateEntry]] =
    for
      _ <- Either.cond(!apply.applies || !guiRunning, (), GuiRunning)
      books <- all()
    yield Calibre.planAll(linked, books.map(b => b.id -> b).toMap).map { e =>
      e.outcome match
        case UpdateOutcome.Change(cs) if apply.applies =>
          e.modify(_.outcome)
            .setTo(
              write(e.calibreId, cs)
                .fold(
                  p => UpdateOutcome.Failed(cs, p),
                  _ => UpdateOutcome.Applied(cs)
                )
            )
        case _ => e
    }

  private def write(id: Calibre.Book.Id, changes: List[Calibre.Change]): Either[Problem, Unit] =
    if changes.isEmpty then Right(())
    else shell.run(Calibre.setMetadataCmd(cfg.calibredb, libArgs, id, changes)).map(_ => ())

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private val GuiRunning =
    Problem.Unclassified(
      Legacy.Text("the Calibre GUI is running — quit it first (calibredb needs exclusive access to the library)")
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def set(id: Calibre.Book.Id, fields: List[CollectionFieldValue]): Either[Problem, Unit] =
    for
      cmd <- Calibre.setCmd(cfg.calibredb, libArgs, id, fields)
      _ <- Either.cond(
        !guiRunning,
        (),
        GuiRunning
      )
      _ <- byId(id).flatMap(_.toRight(Problem.Unclassified(Legacy.Text(shown"there is no Calibre entry $id"))))
      _ <- shell.run(cmd)
    yield ()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def replaceFormat(id: Calibre.Book.Id, file: Path): Either[Problem, Calibre.Book.Format] =
    for
      fmt <- Calibre.formatOf(file)
      _ <- Either.cond(
        !guiRunning,
        (),
        GuiRunning
      )
      _ <- Either.cond(Files.isRegularFile(file), (), Problem.Unclassified(Legacy.Text(s"no such file: $file")))
      _ <- byId(id).flatMap(_.toRight(Problem.Unclassified(Legacy.Text(shown"there is no Calibre entry $id"))))
      _ <- shell.run(Calibre.replaceFormatCmd(cfg.calibredb, libArgs, id, file))
    yield fmt

  private def addCmd(file: Path, meta: Calibre.Push): List[String] =
    Shell.command(cfg.calibredb, "add", file) ++ libArgs ++
      Shell.command("--title", meta.title.trim, "--authors", meta.authors.mkString(" & "), "--duplicates") ++
      meta.doi.toList.flatMap(d => List("--identifier", shown"doi:$d")) ++
      meta.isbn.toList.flatMap(i => Shell.command("--isbn", i)) ++
      (if meta.tags.isEmpty then Nil else List("--tags", meta.tags.mkString(",")))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private def setMetadata(id: Calibre.Book.Id, meta: Calibre.Push): Either[Problem, Unit] =
    val fields = List(
      meta.publisher.map(p => shown"publisher:$p"),
      meta.year.map(y => s"pubdate:$y-01-01"),
      meta.summary.map(c => shown"comments:$c")
    ).flatten
    if fields.isEmpty then Right(())
    else
      val cmd = Shell.command(cfg.calibredb, "set_metadata") ++ libArgs ++ Shell.command(id) ++
        fields.flatMap(f => List("--field", f))
      shell
        .run(cmd)
        .map(_ => ())
        .left
        .map(e => Problem.Unclassified(Legacy.Text(s"added as $id but metadata was not set: ${e.sentence}")))

object Calibre:
  type VolumeNumber = VolumeNumber.T
  object VolumeNumber extends Newtype[Int, Pure]:
    given Display[T] = Display(number => s"${number.value}")

  private val Blank = Set("", "unknown", "unknown author", "untitled", "n/a", "?", "none")

  def isBlank(s: String): Boolean = Blank.contains(Option(s).getOrElse("").trim.toLowerCase(java.util.Locale.ROOT))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def guard(title: api.library.Title, authors: List[AuthorName]): Either[Problem, Unit] =
    val missing = List(
      Option.when(isBlank(title.value))("title"),
      Option.when(authors.forall(a => isBlank(a.value)))("author")
    ).flatten
    Either.cond(
      missing.isEmpty,
      (),
      Problem.Unclassified(
        Legacy.Text(
          s"empty or Unknown ${missing.mkString(" and ")} — fix the metadata first; " +
            "an untitled / Unknown-Author entry is unfindable and must not be created"
        )
      )
    )

  private val Volume = """(?i)\b(?:volume\s*|vol\.\s*|vol\s+)([0-9]+|[ivxlc]+)\b""".r

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def volumeOf(title: api.library.Title): Option[VolumeNumber] =
    Volume
      .findFirstMatchIn(title.value)
      .flatMap(m => m.group(1).toIntOption.orElse(roman(m.group(1))))
      .filter(_ > 0)
      .map(VolumeNumber(_))

  private def roman(s: String): Option[Int] =
    val v = Map('i' -> 1, 'v' -> 5, 'x' -> 10, 'l' -> 50, 'c' -> 100)
    val ds = s.toLowerCase(java.util.Locale.ROOT).toList.map(v)
    Option.when(ds.nonEmpty)(ds.zipAll(ds.drop(1), 0, 0).map((a, b) => if a < b then -a else a).sum)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def citekeyFor(b: Book): api.library.Citekey =
    api.library.Citekey(
      Acquire.citekey(b.authors, b.year, Some(b.title)).value +
        volumeOf(b.title).fold("")(n => shown"_v$n")
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def importTarget(
      ck: api.library.Citekey,
      id: Book.Id,
      explicit: ImportTarget.Explicit,
      existing: Option[Option[Source.CalibreId]]
  ): Either[Problem, ImportTarget] =
    existing match
      case None                                                    => Right(ImportTarget.Create)
      case Some(Some(linked)) if linked.value == id.value.toString => Right(ImportTarget.Update(None))
      case Some(linked) if explicit.asked                          =>
        Right(ImportTarget.Update(linked.map(l => ImportTarget.Update.Previous(l.value))))
      case Some(linked) =>
        val what = linked.fold("a record that is not linked to Calibre")(l => shown"the record of Calibre id $l")
        Left(
          Problem.Unclassified(
            Legacy.Text(
              shown"the generated citekey '$ck' is already $what — importing Calibre id $id would merge two " +
                shown"works into one record. Pass --citekey <another key> for a separate record, or --citekey $ck " +
                "to import into that record on purpose"
            )
          )
        )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def importSummary(fromCalibre: Option[Source.Summary], current: Option[Source.Summary]): Option[Source.Summary] =
    if current.exists(_.value.trim.nonEmpty) then None else fromCalibre

  val ReplaceableFormats: List[Book.Format] = List(Book.Format("pdf"), Book.Format("epub"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def formatOf(file: Path): Either[Problem, Book.Format] =
    val ext = file.getFileName.toString.reverse.takeWhile(_ != '.').reverse.toLowerCase(java.util.Locale.ROOT)
    Either.cond(
      ReplaceableFormats.contains(Book.Format(ext)),
      Book.Format(ext),
      Problem.Unclassified(Legacy.Text(s"'${file.getFileName}' is not a ${ReplaceableFormats.mkString(" or ")} file"))
    )

  def replaceFormatCmd(
      calibredb: CalibreCliConfig.Calibredb,
      libArgs: List[String],
      id: Book.Id,
      file: Path
  ): List[String] =
    Shell.command(calibredb, "add_format") ++ libArgs ++ Shell.command(id, file)

  private val AddedIds = """Added book ids?:\s*([0-9,]+)""".r

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def updatePlan(
      meta: Push,
      current: Book
  ): Either[Problem, List[Change]] =
    val authors = normaliseAuthors(meta.authors)
    guard(meta.title, authors).map { _ =>
      def empty(v: Option[String]) = v.forall(s => isBlank(s) || s.trim == "-")
      def change(f: Field, from: String, to: String) =
        Option.when(from != to)(Change(f, Change.From(from), Change.To(to)))
      val ids = mergeIdentifiers(current.identifiers, meta.doi, meta.isbn)
      List(
        Option.when(current.title.trim != meta.title.trim)(
          Change(
            Field.Title,
            Change.From(current.title.value),
            Change.To(meta.title.value.trim)
          )
        ),
        change(Field.Authors, current.authors.mkString(" & "), authors.mkString(" & ")),
        meta.year.flatMap(y =>
          Option.when(Audit.year(current) != Some(y))(
            Change(
              Field.Pubdate,
              Change.From(Audit.year(current).fold("")(_.toString)),
              Change.To(s"$y-01-01")
            )
          )
        ),
        Option.when(ids != current.identifiers)(
          Change(
            Field.Identifiers,
            Change.From(identifiersValue(current.identifiers)),
            Change.To(identifiersValue(ids))
          )
        ),
        Option.when(
          meta.tags.nonEmpty && meta.tags.distinct.sorted != current.tags.distinct.sorted
        )(
          Change(
            Field.Tags,
            Change.From(current.tags.mkString(",")),
            Change.To(meta.tags.distinct.mkString(","))
          )
        ),
        meta.publisher
          .map(_.value)
          .filter(p => empty(current.publisher.map(_.value)) && !isBlank(p))
          .map(p =>
            Change(
              Field.Publisher,
              Change.From(current.publisher.fold("")(_.value)),
              Change.To(p)
            )
          ),
        meta.summary
          .map(_.value)
          .filter(d => empty(current.comments.map(_.value)) && !isBlank(d))
          .map(d =>
            Change(
              Field.Comments,
              Change.From(current.comments.fold("")(_.value)),
              Change.To(d)
            )
          )
      ).flatten
    }

  def setMetadataCmd(
      calibredb: CalibreCliConfig.Calibredb,
      libArgs: List[String],
      id: Book.Id,
      changes: List[Change]
  ): List[String] =
    Shell.command(calibredb, "set_metadata") ++ libArgs ++ Shell.command(id) ++
      changes.flatMap(c => List("--field", shown"${c.field.name}:${c.to}"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def mergeIdentifiers(
      current: Map[Book.IdentifiersKey, Book.IdentifiersValue],
      doi: Option[api.library.Doi],
      isbn: Option[CalibreGap.Isbn]
  ): Map[Book.IdentifiersKey, Book.IdentifiersValue] =
    def ok(v: String) = v.trim.nonEmpty && !v.contains(",")
    val sameDoi = (d: String) => current.get(Book.IdentifiersKey("doi")).exists(_.value.trim.equalsIgnoreCase(d))
    current ++ doi
      .map(_.value.trim)
      .filter(ok)
      .filterNot(sameDoi)
      .map(d => Book.IdentifiersKey("doi") -> Book.IdentifiersValue(d)) ++
      isbn
        .map(_.value.trim)
        .filter(ok)
        .filterNot(_ => current.get(Book.IdentifiersKey("isbn")).exists(_.trim.nonEmpty))
        .map(i => Book.IdentifiersKey("isbn") -> Book.IdentifiersValue(i))

  def identifiersValue(ids: Map[Book.IdentifiersKey, Book.IdentifiersValue]): String =
    ids.toList.sortBy(_._1).map((k, v) => shown"$k:$v").mkString(",")

  private val Role =
    """(?i)[,;]?\s*\b(?:ed\.|eds\.?|editors?|edited\s+by|trans\.|transl\.|translators?|translated\s+by|tr\.|comp\.|compilers?|hrsg\.?|hg\.|red\.)\s*$""".r

  private val LifeDates =
    """(?i)[,\s]+(?:(?:b|d|fl|ca|c)\.\s*)?\d{3,4}\??(?:\s*[-–]\s*(?:\d{3,4}\??)?)?\.?\s*$""".r
  private val Suffix = Set("jr", "jr.", "sr", "sr.", "ii", "iii", "iv")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def normaliseAuthor(raw: AuthorName): AuthorName =
    val unbracketed = raw.value.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ")
    val bare = Iterator
      .iterate(unbracketed.trim)(s =>
        LifeDates.replaceFirstIn(Role.replaceFirstIn(s, ""), "").trim.stripSuffix(",").stripSuffix(";").trim
      )
      .sliding(2)
      .collectFirst { case Seq(a, b) if a == b => a }
      .getOrElse(unbracketed.trim)
    val parts = bare.split(",").map(_.trim).filter(_.nonEmpty).toList
    val ordered = parts match
      case List(last, first)                                                        => s"$first $last"
      case List(last, first, sfx) if Suffix(sfx.toLowerCase(java.util.Locale.ROOT)) => s"$first $last $sfx"
      case _                                                                        => bare
    AuthorName(ordered.replaceAll("\\s+", " ").trim)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def normaliseAuthors(authors: List[AuthorName]): List[AuthorName] =
    authors.map(normaliseAuthor).filter(_.value.nonEmpty).distinct

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def planAll(linked: List[LinkedRecord], books: Map[Book.Id, Book]): List[UpdateEntry] =
    linked.groupBy(_.calibreId.value).toList.sortBy(kv => kv._1: Int).map { (idValue, rs) =>
      val id = Book.Id(idValue)
      val keys = rs.map(_.citekey.value).distinct.sorted
      val outcome =
        if keys.sizeIs > 1 then UpdateOutcome.Shared
        else
          books.get(id) match
            case None    => UpdateOutcome.Missing
            case Some(b) =>
              updatePlan(rs.head.meta, b).fold(
                p => UpdateOutcome.Refused(p),
                cs => if cs.isEmpty then UpdateOutcome.UpToDate else UpdateOutcome.Change(cs)
              )
      UpdateEntry(id, keys.map(UpdateEntry.Citekeys(_)), outcome)
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def markdownUpdateAll(entries: List[UpdateEntry], applied: CollectionUpdateAll.Applied): String =
    def cell[A](value: A)(using display: Display[A]) =
      display.text(value).replace("|", "\\|").replace("\n", " ").take(80)
    val changing = entries.collect { e =>
      e.outcome match
        case UpdateOutcome.Change(cs)      => (e, cs, "")
        case UpdateOutcome.Applied(cs)     => (e, cs, "written")
        case UpdateOutcome.Failed(cs, why) => (e, cs, s"FAILED: ${why.sentence}")
    }
    val rows = changing.flatMap { (e, cs, note) =>
      cs.map(c =>
        shown"| ${e.calibreId} | ${e.citekeys.mkString(", ")} | ${c.field.name} | ${cell(c.from)} | ${cell(c.to)} | $note |"
      )
    }
    val left = entries.collect { e =>
      e.outcome match
        case UpdateOutcome.Shared =>
          shown"- ${e.calibreId}: linked from ${e.citekeys.mkString(", ")} — update one by hand (`histmersion calibre update <citekey>`)"
        case UpdateOutcome.Missing =>
          shown"- ${e.calibreId}: no such Calibre entry (${e.citekeys.mkString(", ")}) — re-push, or clear the source's calibre id"
        case UpdateOutcome.Refused(why) => shown"- ${e.calibreId} (${e.citekeys.mkString(", ")}): ${why.sentence}"
    }
    val upToDate = entries.count(_.outcome == UpdateOutcome.UpToDate)
    val head =
      if changing.isEmpty then s"_No linked Calibre entry needs updating ($upToDate up to date)._"
      else
        val verb = if applied.applied then "updated" else "would change"
        (List(
          shown"### ${changing.size} Calibre ${Plural.noun(Plural.Count(changing.size.toLong), Plural.Noun.Singular("entry"), Plural.Noun.Plural("entries"))} $verb · $upToDate up to date",
          "",
          "| id | citekey | field | Calibre | record | |",
          "|---:|---|---|---|---|---|"
        ) ++ rows).mkString("\n")
    val tail = if left.isEmpty then "" else s"\n\n**Left alone (${left.size})**\n\n${left.mkString("\n")}"
    val hint =
      if !applied.applied && changing.nonEmpty then "\n\n_Dry run. Re-run with `--apply` (Calibre GUI closed)._" else ""
    head + tail + hint

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val SettableFields: List[CollectionFieldValue.Name] =
    List("title", "authors", "publisher", "pubdate", "languages", "identifiers", "tags", "comments", "series")
      .map(CollectionFieldValue.Name(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def setCmd(
      calibredb: CalibreCliConfig.Calibredb,
      libArgs: List[String],
      id: Book.Id,
      fields: List[CollectionFieldValue]
  ): Either[Problem, List[String]] =
    val unknown = fields.map(_.name).filterNot(SettableFields.contains)
    def value(k: String) = fields.collectFirst { case f if f.name.value == k => f.value.value }
    for
      _ <- Either.cond(
        fields.nonEmpty,
        (),
        Problem.Unclassified(Legacy.Text("nothing to set — pass --field <name>:<value>"))
      )
      _ <- Either.cond(
        unknown.isEmpty,
        (),
        Problem.Unclassified(
          Legacy.Text(s"cannot set ${unknown.mkString(", ")} — settable: ${SettableFields.mkString(", ")}")
        )
      )
      _ <- value("title").fold(Right(()))(t =>
        Either.cond(!isBlank(t), (), Problem.Unclassified(Legacy.Text("refusing a blank or Unknown title")))
      )
      _ <- value("authors").fold(Right(()))(a =>
        Either
          .cond(
            a.split("&").map(_.trim).forall(x => !isBlank(x)),
            (),
            Problem.Unclassified(Legacy.Text("refusing a blank or Unknown author"))
          )
      )
    yield Shell.command(calibredb, "set_metadata") ++ libArgs ++ Shell.command(id) ++
      fields.flatMap(f => List("--field", shown"${f.name}:${f.value}"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parseAddedId(out: String): Option[Book.Id] =
    AddedIds
      .findFirstMatchIn(out)
      .map(_.group(1))
      .flatMap(_.split(",").headOption)
      .flatMap(_.trim.toIntOption)
      .map(Book.Id(_))

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def parseMachineJson(out: String): Either[Problem, List[Book]] =
    if out.trim.isEmpty then Right(Nil)
    else
      RawJson
        .parse(out)
        .left
        .map(e => Problem.Unclassified(Legacy.Text(s"calibredb returned unparseable JSON: $e")))
        .map(_.asArray.toList.flatten.flatMap { j =>
          val c = j.cursor
          c.downField("id").as[Book.Id].toOption.map { id =>
            Book(
              id = id,
              title = c.downField("title").as[Book.Title].getOrElse(Book.Title("")),
              authors = splitAuthors(c.downField("authors").as[String].getOrElse("")),
              pubdate = c.downField("pubdate").as[Book.Pubdate].toOption,
              publisher = c.downField("publisher").as[Book.Publisher].toOption.filter(_.nonEmpty),
              tags = c.downField("tags").as[List[Book.Tags]].getOrElse(Nil),
              comments = c.downField("comments").as[Book.Comments].toOption.filter(_.nonEmpty),
              identifiers = c
                .downField("identifiers")
                .as[Map[Book.IdentifiersKey, Book.IdentifiersValue]]
                .getOrElse(Map.empty),
              formats = c.downField("formats").as[List[Book.Formats]].getOrElse(Nil),
              cover = c.downField("cover").as[Book.Cover].toOption.map(_.trim).filter(_.nonEmpty)
            )
          }
        })

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def parseSqliteJson(out: String, libraryDir: CalibreCliConfig.LibraryDir): Either[Problem, List[Book]] =
    if out.trim.isEmpty then Right(Nil)
    else
      RawJson
        .parse(out)
        .left
        .map(e => Problem.Unclassified(Legacy.Text(s"sqlite3 returned unparseable JSON: $e")))
        .map(_.asArray.toList.flatten.flatMap { j =>
          val c = j.cursor
          val root = Path.of(libraryDir.value)
          def s(f: String) = c.downField(f).as[String].toOption.map(_.trim).filter(_.nonEmpty)
          c.downField("id").as[Book.Id].toOption.map { id =>
            Book(
              id = id,
              title = Book.Title(s("title").getOrElse("")),
              authors = splitAuthors(s("authors").getOrElse("")),
              pubdate = s("pubdate").map(Book.Pubdate(_)),
              publisher = s("publisher").map(Book.Publisher(_)),
              tags = s("tags").toList.flatMap(_.split(",")).map(_.trim).filter(_.nonEmpty).map(Book.Tags(_)),
              comments = s("comments").map(Book.Comments(_)),
              identifiers = s("identifiers").toList
                .flatMap(_.split(","))
                .flatMap { p =>
                  p.split(":", 2) match
                    case Array(k, v) => Some(Book.IdentifiersKey(k.trim) -> Book.IdentifiersValue(v.trim))
                    case _           => None
                }
                .toMap,
              formats = s("formats").toList
                .flatMap(_.split("\\|"))
                .map(_.trim)
                .filter(_.nonEmpty)
                .map(f => Book.Formats(root.resolve(f).toString)),
              cover = s("cover").map(f => Book.Cover(root.resolve(f).toString))
            )
          }
        })

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def splitAuthors(s: String): List[AuthorName] =
    s.split(" & ").map(_.trim).filter(_.nonEmpty).toList.map(AuthorName(_))

  def sqlLiteral(s: String): String = "'" + s.replace("'", "''") + "'"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sqliteQuery(where: String, limit: Paging.Limit): String =
    s"""SELECT b.id AS id, b.title AS title,
       | (SELECT group_concat(a.name, ' & ') FROM authors a
       |    JOIN books_authors_link l ON l.author = a.id WHERE l.book = b.id) AS authors,
       | b.pubdate AS pubdate,
       | (SELECT p.name FROM publishers p
       |    JOIN books_publishers_link l ON l.publisher = p.id WHERE l.book = b.id) AS publisher,
       | (SELECT group_concat(t.name, ',') FROM tags t
       |    JOIN books_tags_link l ON l.tag = t.id WHERE l.book = b.id) AS tags,
       | (SELECT text FROM comments WHERE book = b.id) AS comments,
       | (SELECT group_concat(i.type || ':' || i.val, ',') FROM identifiers i WHERE i.book = b.id) AS identifiers,
       | (SELECT group_concat(b.path || '/' || d.name || '.' || lower(d.format), '|')
       |    FROM data d WHERE d.book = b.id) AS formats,
       | CASE WHEN b.has_cover THEN b.path || '/cover.jpg' END AS cover
       |FROM books b WHERE $where ORDER BY b.id DESC LIMIT ${limit.value.max(1)}""".stripMargin
      .replace("\n", " ")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def originalFor(
      originalsDir: Option[CalibreCliConfig.OriginalsDir],
      citekey: api.library.Citekey
  ): Option[Path] =
    originalsDir.map(d => Path.of(d.value, citekey.value)).filter(Files.isDirectory(_)).flatMap { dir =>
      val s = Files.list(dir)
      try
        s.iterator.asScala
          .filter(p =>
            Set("pdf", "epub")
              .contains(p.getFileName.toString.toLowerCase(java.util.Locale.ROOT).split("\\.").lastOption.getOrElse(""))
          )
          .toList
          .sortBy(_.toString)
          .headOption
      finally s.close()
    }

  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  enum PushFile:
    case Given(path: Path)
    case Local(path: Path)
    case Server

  def pushFile(explicit: Option[Path], local: => Option[Path]): PushFile =
    explicit.map(PushFile.Given(_)).orElse(local.map(PushFile.Local(_))).getOrElse(PushFile.Server)

  enum GapOriginal(val label: GapOriginal.Label) derives CanEqual:
    case Local extends GapOriginal(GapOriginal.Label("local"))

    case Stored extends GapOriginal(GapOriginal.Label("stored"))

    case Unknown extends GapOriginal(GapOriginal.Label("unknown"))

    case Missing extends GapOriginal(GapOriginal.Label("none"))

  object GapOriginal:
    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)

  final case class GapEntry(gap: CalibreGap, original: GapOriginal, counted: GapEntry.Counted)

  object GapEntry:
    enum Counted derives CanEqual:
      case Counted, Uncounted
    object Counted:
      extension (counted: Counted) def counts: Boolean = counted == Counted

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def classify(gaps: List[CalibreGap], local: api.library.Citekey => Option[Path]): List[GapEntry] =
    gaps.map { g =>
      val original =
        if local(g.citekey).isDefined then GapOriginal.Local
        else
          g.storedOriginal match
            case Some(stored) if stored.storedOriginal => GapOriginal.Stored
            case Some(_)                               => GapOriginal.Missing
            case None                                  => GapOriginal.Unknown
      val inCalibre = g.calibreId.exists(_.value.trim.nonEmpty) ||
        g.provenance.exists(_.value.trim.toLowerCase(java.util.Locale.ROOT) == "calibre")
      GapEntry(
        g,
        original,
        counted = (if original != GapOriginal.Missing && !inCalibre then GapEntry.Counted.Counted
                   else GapEntry.Counted.Uncounted)
      )
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def uncountedLine(n: Int): String =
    shown"$n ${Plural.noun(Plural.Count(n.toLong), Plural.Noun.Singular("record"))} without a fetched file — not counted; see the acquire list " +
      "(`histmersion queue acquire`); `--json` lists them."

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def markdownGaps(entries: List[GapEntry]): String =
    def esc(s: String) = s.replace("|", "\\|").replace("\n", " ").trim
    val counted = entries.filter(_.counted.counts)
    val missing = entries.count(_.original == GapOriginal.Missing)
    val head =
      if counted.isEmpty then "_Every source with a fetched file is in Calibre._"
      else
        val rows = counted.map { e =>
          val g = e.gap
          s"| `${g.citekey}` | ${esc(g.title.value).take(70)} | ${g.year.fold("—")(_.toString)} " +
            shown"| ${esc(g.authors.take(2).mkString(", "))} | ${esc(g.provenance.fold("—")(_.value))} | ${e.original.label} |"
        }
        (List(
          s"### ${counted.size} source(s) not in Calibre",
          "",
          "| citekey | title | year | authors | provenance | original |",
          "|---|---|---|---|---|---|"
        )
          ++ rows ++ List(
            "",
            "_Push them with `histmersion calibre sync --apply`: the file is " +
              "`<cli.calibre.originals-dir>/<citekey>/paper.*` on this host (`local`), else the original the server " +
              "stored (`stored`)._"
          )).mkString("\n")
    if missing == 0 then head else s"$head\n\n${uncountedLine(missing)}"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unlinked(
      books: List[Book],
      linked: Set[Book.Id],
      limit: Paging.Limit
  ): List[Book] =
    books.filterNot(b => linked.contains(b.id)).sortBy(b => -b.id.value).take(limit.value.max(1))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def markdownUnlinked(books: List[Book], total: Paging.Page.Total): String =
    if books.isEmpty then "_Every Calibre entry is linked to a source._"
    else
      val lines = books.map { b =>
        val who = b.authors.take(3).mkString(", ") + (if b.authors.sizeIs > 3 then " et al." else "")
        val year = b.year.fold("")(y => s" ($y)")
        val files = if b.formats.isEmpty then "  - no file" else b.formats.map(f => shown"  - `$f`").mkString("\n")
        shown"- **${b.id}** · ${b.title}$year — ${if who.isEmpty then "no author" else who}\n$files"
      }
      val shown = if total.value > books.size then s"${books.size} of $total" else books.size.toString
      (List(
        shown"### $shown Calibre ${Plural.noun(Plural.Count(total.value.toLong), Plural.Noun.Singular("entry"), Plural.Noun.Plural("entries"))} not linked to any source (newest first)",
        ""
      )
        ++ lines ++ List(
          "",
          "_Import one with `histmersion calibre import <id>`, or link it to an existing record with " +
            "`histmersion calibre link <citekey> <id>`._"
        )).mkString("\n")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def markdownSearch(books: List[Book]): String =
    if books.isEmpty then "_No matching books in the Calibre library._"
    else
      val rows = books.map { b =>
        val fmts = b.formats
          .flatMap(_.value.split("\\.").lastOption)
          .map(_.toUpperCase(java.util.Locale.ROOT))
          .distinct
          .mkString(", ")
        val who = b.authors.take(3).mkString(", ") + (if b.authors.sizeIs > 3 then " et al." else "")
        shown"| ${b.id} | ${b.title.value.replace("|", "\\|")} | ${who.replace("|", "\\|")} " +
          s"| ${b.year.map(_.toString).getOrElse("—")} | $fmts |"
      }
      (List(s"### ${books.size} book(s)", "", "| id | title | authors | year | formats |", "|---|---|---|---:|---|")
        ++ rows ++ List("", "_Import one with `histmersion calibre import <id> --citekey <k>`._")).mkString("\n")

  object Audit:

    def norm(s: String): String =
      Normalizer
        .normalize(s, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(java.util.Locale.ROOT)
        .replaceAll("[^a-z0-9]+", " ")
        .trim

    @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
    def titleMatches(a: api.library.Title, b: api.library.Title): Boolean =
      val (x, y) = (norm(a.value), norm(b.value))
      x.nonEmpty && y.nonEmpty && (x.startsWith(y) || y.startsWith(x))

    @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def surname(author: AuthorName): Source.AuthorSurname =
      val name = author.value.replaceAll("\\([^)]*\\)", " ").trim
      Source.AuthorSurname(
        norm(if name.contains(",") then name.takeWhile(_ != ',') else name.split("\\s+").last)
      )

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def authorsMatch(a: List[AuthorName], b: List[AuthorName]): Boolean =
      (a.map(surname).toSet & b.map(surname).toSet).exists(_.value.nonEmpty)

    @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def year(b: Book): Option[Book.Year] =
      b.pubdate.flatMap(_.value.take(4).toIntOption).filter(_ >= 1000).map(n => Book.Year(n.toLong))

    @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
    def junk(b: Book): Boolean =
      isBlank(b.title.value) || b.title.value.length > 300 || b.authors.isEmpty ||
        b.authors.exists(a => isBlank(a.value) || a.value.toLowerCase(java.util.Locale.ROOT).contains("unknown"))

    @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def issues(r: AuditRecord, b: Book): List[AuditIssue] =
      List(
        Option.when(junk(b))(AuditIssue.Junk),
        Option
          .when(!junk(b) && !titleMatches(api.library.Title(r.title.value), b.title))(AuditIssue.Title),
        Option.when(!junk(b) && !authorsMatch(r.authors.map(a => AuthorName(a.value)), b.authors))(AuditIssue.Authors),
        Option.when(r.year.isDefined && year(b).isDefined && r.year.map(y => Book.Year(y.value.toLong)) != year(b))(
          AuditIssue.Year
        )
      ).flatten

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def audit(records: List[AuditRecord], books: Map[Book.Id, Book]): List[AuditFinding] =
      records.groupBy(_.calibreId.value).toList.sortBy(kv => kv._1: Int).flatMap { (idValue, rs) =>
        val id = AuditFinding.CalibreId(idValue)
        val keys = rs.map(r => AuditFinding.Citekeys(r.citekey.value)).sorted
        books.get(Book.Id(idValue)) match
          case None    => List(AuditFinding(id, keys, List(AuditIssue.Missing), None, rs.minBy(_.citekey.value)))
          case Some(b) =>
            val (best, found) = rs.map(r => r -> issues(r, b)).minBy((r, is) => (is.size, r.citekey.value))
            if found.isEmpty then Nil else List(AuditFinding(id, keys, found, Some(b), best))
      }

    private def cell(s: String): String = s.replace("|", "\\|").replace("\n", " ").take(90)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def markdown(findings: List[AuditFinding], checked: CollectionAudit.Checked): String =
      if findings.isEmpty then s"_All $checked linked Calibre entries agree with the corpus._"
      else
        val table =
          "| id | citekey(s) | issue | corpus | Calibre | fix |\n|---:|---|---|---|---|---|\n" +
            findings
              .map { f =>
                val corpus =
                  s"${f.record.title} — ${f.record.authors.mkString("; ")}${f.record.year.fold("")(y => s" ($y)")}"
                val cal =
                  f.calibre.fold("—")(b =>
                    s"${b.title} — ${b.authors.mkString("; ")}${year(b).fold("")(y => s" ($y)")}"
                  )
                val todo =
                  if f.fixable then shown"`histmersion calibre update ${f.record.citekey}`"
                  else "re-push, or clear the source's calibre id"
                shown"| ${f.calibreId} | ${f.citekeys.mkString(", ")} | ${f.issues.map(_.label).mkString("; ")} | ${cell(corpus)} | ${cell(cal)} | $todo |"
              }
              .mkString("\n")
        s"### ${findings.size} of $checked linked Calibre entries disagree with the corpus\n\n$table\n\n" +
          "_`histmersion calibre update --all` lists every change it would make; `--apply` writes them._"

  final case class Book(
      id: Book.Id,
      title: Book.Title,
      authors: List[Book.Authors],
      pubdate: Option[Book.Pubdate],
      publisher: Option[Book.Publisher],
      tags: List[Book.Tags],
      comments: Option[Book.Comments],
      identifiers: Map[Book.IdentifiersKey, Book.IdentifiersValue],
      formats: List[Book.Formats],
      cover: Option[Book.Cover] = None
  ):
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def year: Option[Book.Year] = pubdate
      .map(_.value.take(4))
      .filter(_.forall(_.isDigit))
      .flatMap(_.toIntOption)
      .filter(_ >= Acquire.MinCitekeyYear)
      .map(n => Book.Year(n.toLong))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def doi: Option[api.library.Doi] =
      identifiers.get(Book.IdentifiersKey("doi")).map(v => api.library.Doi(v.value))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def isbn: Option[CalibreGap.Isbn] = identifiers.get(Book.IdentifiersKey("isbn")).map(v => CalibreGap.Isbn(v.value))

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def pick(format: Option[Book.Format]): Option[Book.Formats] =
      val wanted = format.map(_.value.toLowerCase(java.util.Locale.ROOT)).toList ++ List("pdf", "epub")
      wanted.iterator
        .map(ext => formats.find(_.value.toLowerCase(java.util.Locale.ROOT).endsWith("." + ext)))
        .collectFirst { case Some(f) =>
          f
        }

  object Book:
    type Format = Format.T
    object Format extends Newtype[String, Pure]
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Year = api.catalogue.Year
    val Year: api.catalogue.Year.type = api.catalogue.Year

    type Id = Id.T
    object Id extends Newtype[Int, Pure]:
      given Display[T] = Display(id => s"${id.value}")
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Title = api.library.Title
    val Title: api.library.Title.type = api.library.Title
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Authors = AuthorName
    val Authors: AuthorName.type = AuthorName
    type Pubdate = Pubdate.T
    object Pubdate extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
    export CollectionEntry.{Publisher, Tags}
    type Comments = Comments.T
    object Comments extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
      extension (comments: Comments) def nonEmpty: Boolean = comments.value.nonEmpty
    export CollectionEntry.IdentifiersKey
    type IdentifiersValue = IdentifiersValue.T
    object IdentifiersValue extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
      extension (value: IdentifiersValue)
        def trim: IdentifiersValue = IdentifiersValue(value.value.trim)
        def nonEmpty: Boolean = value.value.nonEmpty
        def sameIgnoringCase(other: IdentifiersValue): Boolean = value.value.equalsIgnoreCase(other.value)
    export CollectionEntry.Formats
    type Cover = Cover.T
    object Cover extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
      extension (cover: Cover)
        def trim: Cover = Cover(cover.value.trim)
        def nonEmpty: Boolean = cover.value.nonEmpty

  final case class Change(field: Field, from: Change.From, to: Change.To)

  object Change:
    export CollectionFieldChange.{From, To}

  enum Field(val name: Field.Name):
    case Title extends Field(Field.Name("title"))
    case Authors extends Field(Field.Name("authors"))
    case Pubdate extends Field(Field.Name("pubdate"))
    case Identifiers extends Field(Field.Name("identifiers"))
    case Tags extends Field(Field.Name("tags"))
    case Publisher extends Field(Field.Name("publisher"))
    case Comments extends Field(Field.Name("comments"))

  object Field:
    export CollectionFieldValue.Name

  object Json:

    final case class Book(
        id: Book.Id,
        title: Book.Title,
        authors: List[Book.Authors],
        year: Option[Book.Year],
        publisher: Option[Book.Publisher],
        tags: List[Book.Tags],
        identifiers: Map[Book.IdentifiersKey, Book.IdentifiersValue],
        formats: List[Book.Formats]
    ) derives JsonCodec
    object Book:
      export Calibre.Book.Id
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type Title = api.library.Title
      val Title: api.library.Title.type = api.library.Title
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type Authors = AuthorName
      val Authors: AuthorName.type = AuthorName
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
      type Year = Calibre.Book.Year
      @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
      val Year: Calibre.Book.Year.type = Calibre.Book.Year
      export CollectionEntry.{IdentifiersKey, Publisher, Tags}
      export Calibre.Book.IdentifiersValue
      export CollectionEntry.Formats

      @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
      def of(b: Calibre.Book): Book =
        Book(b.id, b.title, b.authors, b.year, b.publisher, b.tags, b.identifiers, b.formats)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def of(e: CollectionEntry): Book =
        Book(
          Id(e.id.value.toIntOption.getOrElse(0)),
          e.title,
          e.authors,
          e.year,
          e.publisher,
          e.tags,
          e.identifiers.map((k, v) => k -> IdentifiersValue(v.value)),
          e.formats
        )

    final case class Linked(citekey: api.library.Citekey, calibreId: Linked.CalibreId) derives JsonCodec

    object Linked:
      export Calibre.Book.Id as CalibreId

    final case class Replaced(
        citekey: api.library.Citekey,
        calibreId: Replaced.CalibreId,
        replaced: Replaced.Value
    ) derives JsonCodec

    object Replaced:
      export Calibre.Book.Id as CalibreId
      type Value = Value.T
      object Value extends Newtype[String, Pure]

    final case class Updated(
        citekey: api.library.Citekey,
        calibreId: Updated.CalibreId,
        changed: List[Updated.Changed]
    ) derives JsonCodec

    object Updated:
      export Calibre.Book.Id as CalibreId
      export CollectionUpdatedOne.Changed

    final case class Change(field: Change.Field, from: Change.From, to: Change.To) derives JsonCodec

    object Change:
      export CollectionFieldChange.{Field, From, To}

    final case class UpdateRow(
        calibreId: UpdateRow.CalibreId,
        citekeys: List[UpdateRow.Citekeys],
        state: UpdateRow.State,
        changes: List[Change],
        reasons: List[Problem]
    ) derives JsonCodec
    object UpdateRow:
      export Calibre.Book.Id as CalibreId
      export CollectionUpdateRow.{Citekeys, State}

      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def of(e: UpdateEntry): UpdateRow =
        val (state, changes) = e.outcome match
          case UpdateOutcome.Change(cs)    => ("would-change", cs)
          case UpdateOutcome.Applied(cs)   => ("updated", cs)
          case UpdateOutcome.Failed(cs, _) => ("failed", cs)
          case UpdateOutcome.UpToDate      => ("up-to-date", Nil)
          case UpdateOutcome.Shared        => ("shared", Nil)
          case UpdateOutcome.Missing       => ("missing", Nil)
          case UpdateOutcome.Refused(_)    => ("refused", Nil)
        val reason = e.outcome match
          case UpdateOutcome.Failed(_, r) => List(r)
          case UpdateOutcome.Refused(r)   => List(r)
          case _                          => Nil
        UpdateRow(
          e.calibreId,
          e.citekeys.map(k => Citekeys(k.value)),
          State(state),
          changes.map(ch => Change(Change.Field(ch.field.name.value), ch.from, ch.to)),
          reason
        )
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def of(r: CollectionUpdateRow): UpdateRow =
        UpdateRow(
          CalibreId(r.id.value.toIntOption.getOrElse(0)),
          r.citekeys,
          r.state,
          r.changes.map(ch => Change(ch.field, ch.from, ch.to)),
          r.reasons
        )

    final case class AuditRow(
        calibreId: AuditRow.CalibreId,
        citekeys: List[AuditRow.Citekeys],
        issues: List[AuditRow.Issues],
        fix: Option[AuditRow.Fix]
    ) derives JsonCodec
    object AuditRow:
      export Calibre.Book.Id as CalibreId
      export CollectionAudit.Row.{Citekeys, Codes as Issues, Fix}

      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def of(f: AuditFinding): AuditRow =
        AuditRow(
          CalibreId(f.calibreId.value),
          f.citekeys.map(k => Citekeys(k.value)),
          f.issues.map(i => Issues(i.toString)),
          Option.when(f.fixable)(Fix(f.record.citekey.value))
        )
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def of(r: CollectionAudit.Row): AuditRow =
        AuditRow(CalibreId(r.id.value.toIntOption.getOrElse(0)), r.citekeys, r.codes, r.fix)

    final case class GapRow(
        citekey: GapRow.Citekey,
        title: GapRow.Title,
        authors: List[GapRow.Authors],
        doi: Option[GapRow.Doi],
        year: Option[GapRow.Year],
        venue: Option[GapRow.Venue],
        summary: Option[GapRow.Summary],
        topics: List[GapRow.Topics],
        provenance: Option[GapRow.Provenance],
        calibreId: Option[GapRow.CalibreId],
        isbn: Option[GapRow.Isbn],
        storedOriginal: Option[GapRow.StoredOriginal],
        original: GapRow.Original,
        counted: GapRow.Counted
    ) derives JsonCodec
    object GapRow:
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type Citekey = api.library.Citekey
      val Citekey: api.library.Citekey.type = api.library.Citekey
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type Title = api.library.Title
      val Title: api.library.Title.type = api.library.Title
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type Authors = AuthorName
      val Authors: AuthorName.type = AuthorName
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type Doi = api.library.Doi
      val Doi: api.library.Doi.type = api.library.Doi
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
      type Year = Calibre.Book.Year
      @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
      val Year: Calibre.Book.Year.type = Calibre.Book.Year
      export Source.Venue
      export CollectionGapRow.{Provenance, Summary, Topics}
      export Source.CalibreId
      export CollectionGapRow.{Counted, Isbn, Original, StoredOriginal}

      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def of(e: GapEntry): GapRow =
        val g = e.gap
        GapRow(
          g.citekey,
          g.title,
          g.authors.map(a => Authors(a.value)),
          g.doi,
          g.year,
          g.venue,
          g.summary.map(x => Summary(x.value)),
          g.topics.map(x => Topics(x.value)),
          g.provenance.map(x => Provenance(x.value)),
          g.calibreId,
          g.isbn.map(x => Isbn(x.value)),
          g.storedOriginal.map(x => if x.storedOriginal then StoredOriginal.Stored else StoredOriginal.Missing),
          Original(e.original.label.value),
          if e.counted.counts then Counted.Counted else Counted.Uncounted
        )
      def of(r: CollectionGapRow): GapRow =
        GapRow(
          r.citekey,
          r.title,
          r.authors,
          r.doi,
          r.year,
          r.venue,
          r.summary,
          r.topics,
          r.provenance,
          r.calibreId,
          r.isbn,
          r.storedOriginal,
          r.original,
          r.counted
        )

    final case class Gaps(count: Gaps.Count, uncounted: Gaps.Uncounted, total: Gaps.Total, gaps: List[GapRow])
        derives JsonCodec
    object Gaps:
      export CollectionGaps.{Count, Total, Uncounted}

      def of(entries: List[GapEntry]): Gaps =
        Gaps(
          Count.of(entries)(_.counted.counts),
          Uncounted.of(entries)(_.counted.counts),
          Total.of(entries),
          entries.map(GapRow.of)
        )
      def of(g: CollectionGaps): Gaps = Gaps(g.count, g.uncounted, g.total, g.gaps.map(GapRow.of))

  final case class Push(
      title: Push.Title,
      authors: List[Push.Authors],
      doi: Option[Push.Doi] = None,
      isbn: Option[Push.Isbn] = None,
      year: Option[Push.Year] = None,
      publisher: Option[Push.Publisher] = None,
      summary: Option[Push.Summary] = None,
      tags: List[Push.Tags] = Nil
  )

  object Push:
    enum Replace derives CanEqual:
      case Replace, Keep
    object Replace:
      extension (replace: Replace) def replaces: Boolean = replace == Replace
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Title = api.library.Title
    val Title: api.library.Title.type = api.library.Title
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Authors = AuthorName
    val Authors: AuthorName.type = AuthorName
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Doi = api.library.Doi
    val Doi: api.library.Doi.type = api.library.Doi
    export CalibreGap.Isbn
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type Year = Book.Year
    val Year: Book.Year.type = Book.Year
    export CollectionEntry.Publisher
    export Source.Summary
    export CollectionEntry.Tags
