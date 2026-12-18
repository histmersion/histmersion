package com.histmersion
package api.data.storage

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.WireConfig
import kernel.boundary.json.NewtypeJson.given
import WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant
import java.util.Locale

import scala.math.{log, pow}

final case class StorageReport(
    measuring: StorageReport.Measuring,
    measuredAt: Option[StorageReport.At],
    tookMillis: Option[StorageReport.Millis],
    ageSeconds: Option[StorageReport.Seconds],
    entries: Vector[StorageReport.Entry],
    tables: Vector[StorageReport.TableSize],
    volumes: Vector[StorageReport.Volume],
    backups: Option[StorageReport.Backups],
    lowFreeBytes: StorageReport.Entry.Bytes,
    hints: Vector[StorageReport.Hint],
    problems: Vector[StorageReport.Problem]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object StorageReport:
  type Measuring = Measuring.T
  object Measuring extends Newtype[Boolean, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]

  final case class Entry(
      key: Entry.Key,
      label: Entry.Label,
      group: Entry.Group,
      path: Option[Entry.Path],
      bytes: Option[Entry.Bytes],
      files: Option[Entry.Files],
      exists: Entry.Exists,
      partial: Entry.Partial,
      within: Option[Entry.Key],
      detail: Option[Entry.Detail],
      shrink: Option[Entry.Advice],
      volume: Option[Volume.Id],
      host: Entry.Host
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Entry:
    type Key = Key.T
    object Key extends Newtype[String, Pure]

    type Label = Label.T
    object Label extends Newtype[String, Pure]

    type Group = Group.T
    object Group extends Newtype[String, Pure]

    type Path = Path.T
    object Path extends Newtype[String, Pure]

    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      extension (bytes: Bytes)
        def human: Detail =
          val count = unwrap(bytes)
          val units = Vector("kB", "MB", "GB", "TB")
          val formatted =
            if count < 1000L then s"$count B"
            else
              val exponent = units.size.min((log(count.toDouble) / log(1000.0)).toInt)
              val scaled = count.toDouble / pow(1000.0, exponent.toDouble)
              String.format(Locale.ROOT, "%.1f %s", Double.box(scaled), units(exponent - 1))
          Detail.lifted(formatted)

      private[storage] def below(bytes: Bytes, floor: Bytes): Boolean = unwrap(bytes) < unwrap(floor)

      private[storage] def size(bytes: Option[Bytes]): Long = bytes.fold(0L)(unwrap)

    type Files = Files.T
    object Files extends Newtype[Long, Pure]

    type Exists = Exists.T
    object Exists extends Newtype[Boolean, Pure]

    type Partial = Partial.T
    object Partial extends Newtype[Boolean, Pure]

    type Detail = Detail.T
    object Detail extends Newtype[String, Pure]:
      private[storage] def lifted(text: String): Detail = carry(text)
      def named(label: Label, bytes: Bytes): Detail = carry(s"${label.shown} ${bytes.human.shown}")
      def unfinished(label: Label, bytes: Bytes): Detail =
        carry(s"${label.shown} download unfinished ${bytes.human.shown}")
      def of(parts: Vector[Detail]): Option[Detail] =
        Option.when(parts.nonEmpty)(carry(parts.map(part => unwrap(part)).mkString(" · ")))

      enum Listing derives CanEqual:
        case Complete, Truncated

      def listed(directory: Path, names: Vector[Path], listing: Listing): Detail =
        val shown = 8
        val beyond = names.size - shown
        val rest = listing match
          case Listing.Complete if beyond > 0  => s" and $beyond more"
          case Listing.Complete                => ""
          case Listing.Truncated if beyond > 0 => s" and at least $beyond more"
          case Listing.Truncated               => " and more"
        carry(s"${directory.shown}: ${names.take(shown).map(_.shown).mkString(", ")}$rest")

    type Advice = Advice.T
    object Advice extends Newtype[String, Pure]:
      def shrink(key: Key, keep: Backups.Keep): Option[Advice] = key.shown match
        case "backups" =>
          Some(
            if Backups.Keep.kept(keep) then
              carry(s"lower backups.keep (now ${keep.shown}) — the next backup deletes the older archives")
            else carry("set backups.keep (now 0 = keep every archive), or delete old archives")
          )
        case "basemap"   => Some(carry("histmersion basemap rm (one layer: histmersion basemap rm --layer <name>)"))
        case "gazetteer" => Some(carry("delete the cached extracts — histmersion places load fetches them again"))
        case "database"  =>
          Some(carry("histmersion maintenance vacuum; agents.keep-messages-days trims the agents' message traces"))
        case "toolchain"     => Some(carry("histmersion-toolchain remove (needed again only to relink plugins)"))
        case "logs"          => Some(carry("delete old log files (the server reopens them)"))
        case "bundles"       => Some(carry("scratch: safe to empty while no bundle export or import is running"))
        case "acquire-spool" => Some(carry("scratch: safe to empty while no acquisition is running"))
        case "codex-home"    =>
          Some(
            carry(
              "lower agents.providers.codex.keep-sessions-days — older run transcripts are deleted and its SQLite " +
                "files vacuumed while no Codex run uses it (every retention-every-hours); never delete auth.json, its login"
            )
          )
        case other if other.startsWith("cache:") =>
          Some(carry("a cache: safe to delete, it is fetched or rebuilt again"))
        case _ => None

    type Host = Host.T
    object Host extends Newtype[String, Pure]

  final case class TableSize(name: TableSize.Name, bytes: Entry.Bytes) derives KindlingsJsonValueCodec, KindlingsSchema

  object TableSize:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

  final case class Backups(count: Backups.Count, bytes: Entry.Bytes, newest: Option[Backups.File], keep: Backups.Keep)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Backups:
    type Count = Count.T
    object Count extends Newtype[Long, Pure]

    type File = File.T
    object File extends Newtype[String, Pure]

    type Keep = Keep.T
    object Keep extends Newtype[Int, Pure]:
      private[storage] def kept(keep: Keep): Boolean = unwrap(keep) > 0

  final case class Volume(id: Volume.Id, totalBytes: Entry.Bytes, freeBytes: Entry.Bytes)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Volume:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

  type Hint = Hint.T
  object Hint extends Newtype[String, Pure]:
    def of(entries: Vector[Entry], volumes: Vector[Volume], lowFree: Entry.Bytes): Vector[Hint] =
      volumes
        .filter(volume => Entry.Bytes.below(bytes = volume.freeBytes, floor = lowFree))
        .sortBy(volume => Entry.Bytes.size(Some(volume.freeBytes)))
        .map { volume =>
          val biggest = entries
            .filter(entry => entry.within.isEmpty && entry.volume.contains(volume.id) && entry.shrink.isDefined)
            .filter(entry => Entry.Bytes.size(entry.bytes) > 0L)
            .sortBy(entry => -Entry.Bytes.size(entry.bytes))
            .take(3)
          val head = s"Low disk space on ${volume.id.shown}: ${volume.freeBytes.human.shown} free of " +
            s"${volume.totalBytes.human.shown}"
          if biggest.isEmpty then carry(s"$head.")
          else
            carry(
              s"$head. Biggest here: " + biggest
                .map(entry =>
                  s"${entry.label.shown} ${entry.bytes.fold("")(_.human.shown)} (${entry.shrink.fold("")(_.shown)})"
                )
                .mkString("; ") + "."
            )
        }

  type Problem = Problem.T
  object Problem extends Newtype[String, Pure]:
    type Unreadable = Unreadable.T
    object Unreadable extends Newtype[Long, Pure]

    def unavailable(store: Entry.Key): Problem = carry(s"${store.shown}: storage could not be measured")
    def unreadable(store: Entry.Key, count: Unreadable): Problem =
      carry(s"${store.shown}: ${count.shown} entries could not be read")
    def limited(store: Entry.Key): Problem =
      carry(s"${store.shown}: measurement stopped at its cap; partial sizes are lower bounds")
    def database: Problem = carry("database size: the database could not be measured")
    def tables: Problem = carry("largest tables: the tables could not be measured")
    def backups: Problem = carry("backups: the archives could not be listed")
    def unlisted(directory: Entry.Path): Problem = carry(s"${directory.shown}: the directory could not be listed")

  def markdown(report: StorageReport): Markdown =
    val rows = report.entries.map { entry =>
      val size = entry.bytes.fold(if entry.exists == Entry.Exists(literal = true) then "—" else "not there")(
        _.human.shown
      )
      val bounded = if entry.partial == Entry.Partial(literal = true) then s"at least $size" else size
      val detail = entry.detail.fold("")(_.shown)
      val path = entry.path.fold("")(_.shown)
      Vector(s"## ${entry.label.shown}", s"$bounded · $path", detail) ++ entry.shrink.map(_.shown)
    }.flatten
    val tables = Option
      .when(report.tables.nonEmpty)(
        "largest tables: " + report.tables
          .map(table => s"${table.name.shown} ${table.bytes.human.shown}")
          .mkString(", ")
      )
      .toVector
    val backups = report.backups.toVector.map(found =>
      s"backups: ${found.count.shown} archives, ${found.bytes.human.shown}" +
        found.newest.fold("")(newest => s", newest ${newest.shown}")
    )
    val volumes = Option.when(report.volumes.nonEmpty)("## Volumes").toVector ++ report.volumes.map(volume =>
      s"${volume.id.shown}: ${volume.freeBytes.human.shown} free of ${volume.totalBytes.human.shown}"
    )
    val measuring = Option.when(report.measuring == Measuring(literal = true))("measuring…").toVector
    val lines = measuring ++ rows ++ tables ++ backups ++ volumes ++ report.hints.map(hint => s"hint: ${hint.shown}") ++
      report.problems.map(problem => s"problem: ${problem.shown}")
    Markdown.lines(if lines.isEmpty then Vector("No registered storage locations.") else lines)
