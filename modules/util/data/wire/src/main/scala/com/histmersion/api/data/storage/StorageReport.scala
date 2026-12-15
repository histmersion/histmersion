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

import java.util.Locale

import scala.math.{log, pow}

final case class StorageReport(
    entries: Vector[StorageReport.Entry],
    volumes: Vector[StorageReport.Volume],
    problems: Vector[StorageReport.Problem]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object StorageReport:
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

    type Advice = Advice.T
    object Advice extends Newtype[String, Pure]

    type Host = Host.T
    object Host extends Newtype[String, Pure]

  final case class Volume(id: Volume.Id, totalBytes: Entry.Bytes, freeBytes: Entry.Bytes)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Volume:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

  type Problem = Problem.T
  object Problem extends Newtype[String, Pure]:
    type Unreadable = Unreadable.T
    object Unreadable extends Newtype[Long, Pure]

    def unavailable(store: Entry.Key): Problem = carry(s"${store.shown}: storage could not be measured")
    def unreadable(store: Entry.Key, count: Unreadable): Problem =
      carry(s"${store.shown}: ${count.shown} entries could not be read")
    def limited(store: Entry.Key): Problem =
      carry(s"${store.shown}: measurement stopped at its cap; partial sizes are lower bounds")

  def markdown(report: StorageReport): Markdown =
    val rows = report.entries.map { entry =>
      val size = entry.bytes.fold("not there")(_.human.shown)
      val bounded = if entry.partial == Entry.Partial(literal = true) then s"at least $size" else size
      val detail = entry.detail.fold("")(_.shown)
      val path = entry.path.fold("")(_.shown)
      Vector(s"## ${entry.label.shown}", s"$bounded · $path", detail) ++ entry.shrink.map(_.shown)
    }.flatten
    val volumes = Option.when(report.volumes.nonEmpty)("## Volumes").toVector ++ report.volumes.map(volume =>
      s"${volume.id.shown}: ${volume.freeBytes.human.shown} free of ${volume.totalBytes.human.shown}"
    )
    val lines = rows ++ volumes ++ report.problems.map(problem => s"problem: ${problem.shown}")
    Markdown.lines(if lines.isEmpty then Vector("No registered storage locations.") else lines)
