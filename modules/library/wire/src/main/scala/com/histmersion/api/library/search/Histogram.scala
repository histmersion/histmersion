package com.histmersion.api.library.search

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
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
    tree: Vector[Histogram.Node]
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

  final case class Node(key: Node.Key, label: Node.Label, count: Count, children: Vector[Node])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Node:
    type Key = Key.T
    object Key extends Newtype[String, Pure]

    type Label = Label.T
    object Label extends Newtype[String, Pure]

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
        s"| ${run.start.reckoned}–${run.end.reckoned} | ${run.count.shown} | ${bar(run.count.number, most)} |$merged"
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
