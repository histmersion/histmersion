package com.histmersion
package api.library.search

import api.kernel.Markdown
import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class Histogram(
    from: Year,
    to: Year,
    bucket: Histogram.Width,
    buckets: Vector[Histogram.Bucket],
    by: Histogram.Axis,
    unit: Histogram.Unit,
    total: Histogram.Count,
    depth: Histogram.Depth,
    asOf: Option[Year],
    tree: Vector[Histogram.Node],
    undated: Histogram.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Histogram:
  final case class Asked(
      by: Option[Axis],
      unit: Option[Unit],
      filter: Search.Asked,
      depth: Option[Depth],
      asOf: Option[Year],
      samples: Option[Samples],
      size: Option[Width]
  )

  final case class Bucket(start: Year, end: Year, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Node(
      label: Node.Label,
      key: Node.Key,
      kind: Node.Kind,
      start: Option[Year],
      end: Option[Year],
      placeId: Option[Node.PlaceId],
      count: Count,
      overlap: Count,
      contested: Facet.Contested,
      alsoUnder: Vector[Node.Label],
      children: Vector[Node],
      samples: Vector[Node.Sample]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Node:
    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[search] def years(start: Year, end: Year): Key = carry(s"time:${start.shown}:${end.shown}")

    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      private[search] def years(start: Year, end: Year): Label = carry(Year.span(start = Some(start), end = Some(end)))

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      def time: Kind = Kind("time")
      def region: Kind = Kind("region")

    type PlaceId = PlaceId.T
    object PlaceId extends Newtype[String, Pure]

    final case class Sample(citekey: Citekey, title: Source.Title) derives KindlingsJsonValueCodec, KindlingsSchema

    def years(
        start: Year,
        end: Year,
        count: Count,
        overlap: Count,
        children: Vector[Node],
        samples: Vector[Sample]
    ): Node =
      Node(
        label = Label.years(start = start, end = end),
        key = Key.years(start = start, end = end),
        kind = Kind.time,
        start = Some(start),
        end = Some(end),
        placeId = None,
        count = count,
        overlap = overlap,
        contested = Facet.Contested.settled,
        alsoUnder = Vector.empty,
        children = children,
        samples = samples
      )

    def unlocated(count: Count, samples: Vector[Sample]): Node =
      Node(
        label = Label("unlocated"),
        key = Key("unlocated"),
        kind = Kind.region,
        start = None,
        end = None,
        placeId = None,
        count = count,
        overlap = Count(0),
        contested = Facet.Contested.settled,
        alsoUnder = Vector.empty,
        children = Vector.empty,
        samples = samples
      )

  type Width = Width.T
  object Width extends Newtype[Long, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    extension (count: Count) private[search] def number: Int = unwrap(count)

    private[search] def after(count: Count): Count = carry(unwrap(count) + 1)

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]

  type Samples = Samples.T
  object Samples extends Newtype[Int, Pure]

  type Axis = Axis.T
  object Axis extends Newtype[String, Pure]:
    def time: Axis = Axis("time")

  type Unit = Unit.T
  object Unit extends Newtype[String, Pure]:
    extension (unit: Unit)
      private[search] def starts: Boolean = unwrap(unit) == "starts"
      private[search] def one: String = unwrap(unit).stripSuffix("s")

  final private case class Run(start: Year, end: Year, count: Count, merged: Count)

  def markdown(histogram: Histogram): Markdown =
    val drawn = if histogram.by == Axis.time && histogram.tree.isEmpty then bars(histogram) else grouped(histogram)
    if histogram.undated.number == 0 then drawn
    else Markdown.lines(Vector(drawn.shown, "", undatedNote(histogram)))

  private def undatedNote(histogram: Histogram): String =
    val noun = if histogram.unit.starts then "source" else histogram.unit.one
    val counted = if histogram.undated.number == 1 then s"1 $noun has" else s"${histogram.undated.shown} ${noun}s have"
    s"_$counted no date and cannot be placed in time; they are left out above._"

  private def grouped(histogram: Histogram): Markdown =
    val span = s"${histogram.from.reckoned} → ${histogram.to.reckoned}"
    val unit = histogram.unit.shown
    if histogram.tree.isEmpty then Markdown.lines(Vector(s"_No $unit to group for $span._"))
    else
      val head =
        s"### $unit by ${histogram.by.shown} · $span" + histogram.asOf.fold("")(year => s" · as of ${year.reckoned}")
      val note = s"_Counts are non-additive: each ${histogram.unit.one} is counted in every bucket it overlaps, so " +
        "children never sum to their parent — \"N in more than one …\" is how many are double-counted._"
      Markdown.lines(Vector(Vector(head, "", lines(histogram.tree, unit, 0).mkString("\n"), "", note).mkString("\n")))

  private def lines(nodes: Vector[Node], unit: String, depth: Int): Vector[String] =
    val pad = "  " * depth
    nodes.flatMap { node =>
      val over =
        if node.overlap.number > 0 then s" · ${node.overlap.shown} in more than one ${childNoun(node)}" else ""
      val when =
        if node.kind == Node.Kind.time then ""
        else Some(Year.span(start = node.start, end = node.end)).filter(_.nonEmpty).fold("")(period => s" · $period")
      val id = node.placeId.fold("")(place => s" `${place.shown}`")
      val line = s"$pad- **${node.label.shown}**${node.contested.mark(node.label.shown)}$id — " +
        s"${node.count.shown} $unit$over$when"
      val samples = node.samples.map(sample => s"$pad  - ${sample.citekey.shown} — ${sample.title.shown}")
      (line +: lines(node.children, unit, depth + 1)) ++ samples
    }

  private def childNoun(node: Node): String =
    if node.children.exists(_.kind == Node.Kind.time) then "period" else "subregion"

  private def bars(histogram: Histogram): Markdown =
    val span = s"${histogram.from.reckoned} → ${histogram.to.reckoned}"
    if histogram.buckets.isEmpty then Markdown.lines(Vector(s"_No time buckets for $span._"))
    else
      val runs = collapsed(histogram.buckets)
      val most = runs.map(_.count.number).max
      val starts = histogram.unit.starts
      val column = if starts then "sources" else histogram.unit.shown
      val head =
        if starts then s"### sources starting per ${histogram.bucket.shown} yrs · $span"
        else s"### ${histogram.unit.shown} per ${histogram.bucket.shown} yrs · $span"
      val filled = histogram.buckets.count(_.count.number > 0).toString
      val note =
        if starts then
          s"_$filled non-empty bucket(s); each source is counted ONCE, in the bucket its period starts in, " +
            "so the bars do sum to the total._"
        else
          s"_$filled non-empty bucket(s); each ${histogram.unit.one} is counted in every bucket its period " +
            "overlaps, so the bars do not sum to a total._"
      val rows = runs.map { run =>
        val merged = if run.merged.number > 1 then s" _(${run.merged.shown} buckets)_" else ""
        s"| ${run.start.reckoned}–${run.end.reckoned} | ${run.count.shown} | ${bar(count = run.count.number, most = most)} |$merged"
      }
      Markdown.lines(
        Vector(
          (Vector(head, "", s"| period | $column | |", "|---|---:|---|") ++ rows ++ Vector("", note)).mkString("\n")
        )
      )

  private def bar(count: Int, most: Int): String =
    if count == 0 then "" else "█" * Math.max(1, Math.round(count.toDouble / most * 24).toInt)

  private def collapsed(buckets: Vector[Bucket]): Vector[Run] =
    val single =
      buckets.map(bucket => Run(start = bucket.start, end = bucket.end, count = bucket.count, merged = Count(1)))
    if buckets.sizeIs <= 12 then single
    else
      @tailrec def loop(rest: Vector[Run], done: Vector[Run], open: Option[Run]): Vector[Run] = rest match
        case next +: tail =>
          open match
            case Some(run) if run.count.number == next.count.number =>
              loop(
                rest = tail,
                done = done,
                open = Some(Run(start = run.start, end = next.end, count = run.count, merged = Count.after(run.merged)))
              )
            case Some(run) => loop(rest = tail, done = done :+ run, open = Some(next))
            case None      => loop(rest = tail, done = done, open = Some(next))
        case _ => done ++ open.toVector
      loop(rest = single, done = Vector.empty, open = None)
