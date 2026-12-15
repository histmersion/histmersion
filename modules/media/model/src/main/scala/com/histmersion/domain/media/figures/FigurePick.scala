package com.histmersion
package domain.media.figures

import domain.media.assets.Name
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.math.abs

final case class FigurePick(
    name: Name,
    width: Option[FigurePick.Pixels],
    height: Option[FigurePick.Pixels],
    refs: FigurePick.References,
    firstAt: Option[FigurePick.Position]
):
  import FigurePick.*

  private def dimensions: Option[(Int, Int)] =
    for
      width <- width.map(Pixels.number).filter(_ > 0)
      height <- height.map(Pixels.number).filter(_ > 0)
    yield (width, height)

  private def portrait: Option[(Pixels, Pixels)] = dimensions.flatMap { (w, h) =>
    Option.when(h.toDouble / w >= 1.2 && h.toDouble / w <= 1.6)((Pixels.of(w), Pixels.of(h)))
  }

  def rejection(rules: Rules, scans: Set[(Pixels, Pixels)]): Option[Rejection] = dimensions match
    case None         => Some(Rejection.NoSize)
    case Some((w, h)) =>
      if w.max(h).toDouble / w.min(h) > Ratio.number(rules.maxAspect) then Some(Rejection.Strip)
      else if w.min(h) < Pixels.number(rules.minSide) || w.toLong * h < Area.number(rules.minArea) then
        Some(Rejection.Small)
      else if References.number(refs) > References.number(rules.maxRefs) then Some(Rejection.Repeated)
      else if scans((Pixels.of(w), Pixels.of(h))) then Some(Rejection.PageScan)
      else None

  def score(rules: Rules): Score =
    val area = dimensions.fold(0.0)((w, h) => w.toDouble * h)
    val early = Filename.page(Filename.lift.carried(name)) match
      case Some(page) => Page.number(page) <= Page.number(rules.earlyPages)
      case None       => firstAt.forall(position => Position.number(position) <= 1.0 / 3)
    Score.of(if early then area else area / 2)

object FigurePick:
  final case class Rules(
      minSide: Pixels,
      minArea: Area,
      maxAspect: Ratio,
      maxRefs: References,
      earlyPages: Page,
      pageScanMin: Count
  )

  enum Rejection derives CanEqual:
    case NoSize, Strip, Small, Repeated, PageScan

  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Pure]:
    private[figures] def of(value: Int): Pixels = carry(value)
    private[figures] def number(value: Pixels): Int = unwrap(value)
  type Area = Area.T
  object Area extends Newtype[Long, Pure]:
    private[figures] def number(value: Area): Long = unwrap(value)
  type Ratio = Ratio.T
  object Ratio extends Newtype[Double, Pure]:
    private[figures] def number(value: Ratio): Double = unwrap(value)
  type References = References.T
  object References extends Newtype[Int, Pure]:
    private[figures] def of(value: Int): References = carry(value)
    private[figures] def number(value: References): Int = unwrap(value)
  type Position = Position.T
  object Position extends Newtype[Double, Pure]:
    private[figures] def of(value: Double): Position = carry(value)
    private[figures] def number(value: Position): Double = unwrap(value)
  type Page = Page.T
  object Page extends Newtype[Int, Pure]:
    private[figures] def of(value: Int): Page = carry(value)
    private[figures] def number(value: Page): Int = unwrap(value)
  private object Order extends Newtype[Int, Pure]:
    private[figures] def of(value: Int): T = carry(value)
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[figures] def number(value: Count): Int = unwrap(value)
  type Score = Score.T
  object Score extends Newtype[Double, Pure]:
    private[figures] def of(value: Double): Score = carry(value)

  private object Filename extends Newtype[String, Pure]:
    private def paged = "^fig-(\\d{1,5})-\\d+(?:-\\d+)?\\.[A-Za-z0-9]+$".r
    private def sequenced = "^image_(\\d{1,7})(?:_.*)?\\.[A-Za-z0-9]+$".r
    def page(name: T): Option[Page] = unwrap(name) match
      case paged(page) => Option(page).flatMap(_.toIntOption).map(Page.of)
      case _           => None
    def order(name: T): Order.T = Order.of(
      page(name)
        .map(Page.number)
        .getOrElse(unwrap(name) match
          case sequenced(number) => Option(number).flatMap(_.toIntOption).getOrElse(Int.MaxValue)
          case _                 => Int.MaxValue)
    )

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def referenced(text: Text, figures: Vector[FigurePick]): Vector[FigurePick] =
      val body = unwrap(text)
      val matches = "assets/([A-Za-z0-9._-]+)".r.findAllMatchIn(body).toVector.groupBy(_.group(1))
      figures.map { figure =>
        val uses = matches.getOrElse(Name.text(figure.name), Vector.empty)
        figure
          .modify(_.refs)
          .setTo(References.of(uses.size))
          .modify(_.firstAt)
          .setTo(uses.headOption.map(first => Position.of(first.start.toDouble / body.length)))
      }

  def pageScanSizes(figures: Vector[FigurePick], rules: Rules): Set[(Pixels, Pixels)] =
    val sizes = figures.flatMap(_.portrait)
    sizes.distinct.filter { (width, height) =>
      sizes.count { (otherWidth, otherHeight) =>
        abs(Pixels.number(width) - Pixels.number(otherWidth)) <= Pixels.number(width) * 0.02 &&
        abs(Pixels.number(height) - Pixels.number(otherHeight)) <= Pixels.number(height) * 0.02
      } >= Count.number(rules.pageScanMin).max(2)
    }.toSet

  def choose(figures: Vector[FigurePick], rules: Rules): Option[FigurePick] =
    val scans = pageScanSizes(figures, rules)
    val names = Name.ordered(figures.map(_.name).distinct).zipWithIndex.toMap
    figures
      .filter(_.rejection(rules, scans).isEmpty)
      .sortBy { figure =>
        (
          figure.score(rules),
          Filename.order(Filename.lift.carried(figure.name)),
          figure.firstAt.fold(1.0)(Position.number),
          names(figure.name)
        )
      }(using
        Ordering.Tuple4(using
          summon[Ordering[Score]].reverse,
          summon[Ordering[Order.T]],
          Ordering.Double.TotalOrdering,
          Ordering.Int
        )
      )
      .headOption
