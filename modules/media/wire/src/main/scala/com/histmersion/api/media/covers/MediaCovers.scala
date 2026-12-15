package com.histmersion
package api.media.covers

import api.kernel.Markdown
import api.media.assets.Asset
import api.media.pictures.Picture
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

object MediaCovers:
  final case class Request(
      dryRun: Option[Flag],
      limit: Option[Limit],
      citekey: Option[Asset.Source],
      refresh: Option[Flag],
      covers: Option[Flag],
      illustrations: Option[Flag],
      isbn: Option[Text],
      calibre: Option[Flag],
      openLibrary: Option[Flag]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Report(
      dryRun: Flag,
      sources: Count,
      covers: Count,
      illustrations: Count,
      lines: Vector[Line],
      skipped: Vector[Tally],
      failed: Vector[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Line(citekey: Asset.Source, role: Text, provider: Picture.Provider, detail: Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Tally(key: Text, n: Count, allowed: Flag) derives KindlingsJsonValueCodec, KindlingsSchema

  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    def bounded(value: Option[Limit]): Limit = carry(value.map(unwrap).filter(_ > 0).getOrElse(Int.MaxValue))
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)
    def ranked(values: Vector[Tally]): Vector[Tally] = values.sortBy(value => -unwrap(value.n))
    private[covers] def counted(value: Count, noun: String): String =
      s"${unwrap(value).toString} $noun${if unwrap(value) == 1 then "" else "s"}"
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def ordered(values: Vector[Text]): Vector[Text] = values.sortWith { (left, right) =>
      precedes(left = unwrap(left), right = unwrap(right), leftAt = 0, rightAt = 0)
    }

    @tailrec private def precedes(left: String, right: String, leftAt: Int, rightAt: Int): Boolean =
      if leftAt >= left.length then rightAt < right.length
      else if rightAt >= right.length then false
      else
        val one = left.codePointAt(leftAt)
        val two = right.codePointAt(rightAt)
        if one != two then one < two
        else
          precedes(
            left = left,
            right = right,
            leftAt = leftAt + Character.charCount(one),
            rightAt = rightAt + Character.charCount(two)
          )

  def markdown(report: Report): Markdown =
    val mode = if report.dryRun == Flag(literal = true) then "dry run — nothing stored" else "stored"
    val verb = if report.dryRun == Flag(literal = true) then "would link" else "linked"
    val lines = report.lines.map(line =>
      val title = if line.provider == Picture.Provider("calibre") then "Calibre library"
      else if line.provider == Picture.Provider("open-library") then "Open Library"
      else if line.provider == Picture.Provider("source") then "source figures"
      else line.provider.shown
      s"- [[${line.citekey.shown}]] — ${line.role.shown} from $title: `${line.detail.shown}`"
    )
    val skipped = report.skipped.map(tally => s"- ${tally.key.shown}: ${tally.n.shown}")
    val failed = report.failed.map(note => s"- ${note.shown}")
    Markdown.lines(
      Vector(
        s"# Source pictures ($mode)",
        "",
        s"${Count.counted(report.sources, "source")} looked at · $verb ${Count.counted(report.covers, "cover")} and ${Count.counted(report.illustrations, "illustration")}"
      ) ++ (if lines.isEmpty then Vector.empty else Vector("") ++ lines) ++ (if skipped.isEmpty then Vector.empty
                                                                             else
                                                                               Vector("", "**None for**") ++ skipped) ++
        (if failed.isEmpty then Vector.empty else Vector("", "**Failed**") ++ failed)
    )
