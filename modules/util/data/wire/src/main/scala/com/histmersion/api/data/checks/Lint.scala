package com.histmersion
package api.data.checks

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Lint(rules: Vector[Lint.Rule], fixed: Vector[Lint.Applied])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Lint:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    extension (count: Count)
      private[checks] def size: Int = unwrap(count)
      private[checks] def isClean: Boolean = unwrap(count) == 0
      private[checks] def plus(other: Count): Count = carry(unwrap(count) + unwrap(other))

  type Target = Target.T
  object Target extends Newtype[String, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  type Applied = Applied.T
  object Applied extends Newtype[String, Pure]

  type Repair = Repair.T
  object Repair extends Newtype[Boolean, Pure]:
    extension (repair: Repair)
      def chosen[A](repairing: => A, reading: => A): A = if unwrap(repair) then repairing else reading

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def of(markdown: Markdown): Text = lift.carried(markdown)

    extension (text: Text) def markdown: Markdown = Markdown.lift.carried(text)

  final case class Asked(
      rules: Option[Vector[Name]],
      fix: Option[Repair],
      article: Option[Subject],
      source: Option[Subject]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Answer(markdown: Text) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Item(citekey: Target, detail: Detail) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Rule(rule: Name, description: Description, count: Count, items: Vector[Item])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Fixed(
      applied: Vector[Applied],
      edgesResolved: Count,
      sourcesReindexed: Count,
      chunksWritten: Count,
      remaining: Count,
      findingsRegeocoded: Count,
      findingsPlaced: Count,
      placesReclassified: Count,
      placesMerged: Count,
      placesRelocated: Count,
      pointAreasRemoved: Count,
      pointAreasRemaining: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Fixed:
    extension (done: Fixed)
      def followedBy(pass: Fixed): Fixed = Fixed(
        applied = done.applied ++ pass.applied,
        edgesResolved = done.edgesResolved.plus(pass.edgesResolved),
        sourcesReindexed = done.sourcesReindexed.plus(pass.sourcesReindexed),
        chunksWritten = done.chunksWritten.plus(pass.chunksWritten),
        remaining = pass.remaining,
        findingsRegeocoded = done.findingsRegeocoded.plus(pass.findingsRegeocoded),
        findingsPlaced = done.findingsPlaced.plus(pass.findingsPlaced),
        placesReclassified = done.placesReclassified.plus(pass.placesReclassified),
        placesMerged = done.placesMerged.plus(pass.placesMerged),
        placesRelocated = done.placesRelocated.plus(pass.placesRelocated),
        pointAreasRemoved = done.pointAreasRemoved.plus(pass.pointAreasRemoved),
        pointAreasRemaining = pass.pointAreasRemaining
      )

    def again(pass: Fixed): Repeat =
      val stale = !pass.remaining.isClean && !pass.sourcesReindexed.isClean
      val areas = !pass.pointAreasRemaining.isClean && !pass.pointAreasRemoved.isClean
      if stale || areas then Repeat.Again else Repeat.Done

    enum Repeat derives CanEqual:
      case Again, Done

    def markdown(fixed: Fixed): Markdown =
      val counts = Vector(
        "edges resolved" -> fixed.edgesResolved,
        "sources reindexed" -> fixed.sourcesReindexed,
        "chunks written" -> fixed.chunksWritten,
        "still stale" -> fixed.remaining,
        "findings re-geocoded" -> fixed.findingsRegeocoded,
        "findings placed" -> fixed.findingsPlaced,
        "places reclassified" -> fixed.placesReclassified,
        "places merged" -> fixed.placesMerged,
        "places relocated" -> fixed.placesRelocated,
        "point areas removed" -> fixed.pointAreasRemoved,
        "point areas remaining" -> fixed.pointAreasRemaining
      ).filterNot((_, count) => count.isClean).map((label, count) => s"- $label: ${count.shown}")
      val applied = fixed.applied.map(line => s"- fixed: ${line.shown}")
      Markdown.lines(
        ("### Lint fixes" +: (if applied.isEmpty then Vector("_nothing to fix_") else applied)) ++ counts
      )

  def markdown(report: Lint): Markdown =
    val fixed = report.fixed.map(line => s"- fixed: ${line.shown}")
    val (clean, dirty) = report.rules.partition(_.count.isClean)
    val total = dirty.map(_.count.size).sum
    val head =
      if dirty.isEmpty then s"### Lint: clean (${report.rules.size.toString} rule(s) checked)"
      else
        s"### Lint: ${total.toString} finding(s) across ${dirty.size.toString} of ${report.rules.size.toString} rule(s)"
    val blocks = dirty.flatMap { rule =>
      val items = rule.items.map(item => s"- **${item.citekey.shown}** — ${item.detail.shown}")
      val more =
        if rule.count.size > rule.items.size then
          Vector(s"- _… and ${(rule.count.size - rule.items.size).toString} more_")
        else Vector.empty
      Vector("", s"#### ${rule.rule.shown} (${rule.count.shown})", s"_${rule.description.shown}_", "") ++ items ++ more
    }
    val cleanLine =
      if clean.isEmpty then Vector.empty else Vector("", s"_clean: ${clean.map(_.rule.shown).mkString(", ")}_")
    val prefix = if fixed.isEmpty then Vector.empty else fixed :+ ""
    Markdown.lines(prefix ++ (head +: blocks) ++ cleanLine)
