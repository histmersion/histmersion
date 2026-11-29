package com.histmersion
package domain.media.figures

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object FigurePick:

  type Page = Page.T
  object Page extends Newtype[Int, Pure]
  type Order = Order.T
  object Order extends Newtype[Int, Pure]
  type Rejection = Rejection.T
  object Rejection extends Newtype[String, Pure]
  type Score = Score.T
  object Score extends Newtype[Double, Pure]
  type ConvertedText = ConvertedText.T
  object ConvertedText extends Newtype[String, Pure]

  final case class Figure(
      name: Figure.Name,
      width: Option[Figure.Width],
      height: Option[Figure.Height],
      refs: Figure.Refs = Figure.Refs(1),
      firstAt: Option[Figure.FirstAt] = None
  )

  object Figure:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Width = Width.T
    object Width extends Newtype[Int, Pure]
    type Height = Height.T
    object Height extends Newtype[Int, Pure]
    type Refs = Refs.T
    object Refs extends Newtype[Int, Pure]
    type FirstAt = FirstAt.T
    object FirstAt extends Newtype[Double, Pure]

  final case class Rules(
      minSide: Rules.MinSide = Rules.MinSide(160),
      minArea: Rules.MinArea = Rules.MinArea(40000),
      maxAspect: Rules.MaxAspect = Rules.MaxAspect(4.0),
      maxRefs: Rules.MaxRefs = Rules.MaxRefs(2),
      earlyPages: Rules.EarlyPages = Rules.EarlyPages(6),
      pageScanMin: Rules.PageScanMin = Rules.PageScanMin(5)
  )

  object Rules:
    type MinSide = MinSide.T
    object MinSide extends Newtype[Int, Pure]
    type MinArea = MinArea.T
    object MinArea extends Newtype[Int, Pure]
    type MaxAspect = MaxAspect.T
    object MaxAspect extends Newtype[Double, Pure]
    type MaxRefs = MaxRefs.T
    object MaxRefs extends Newtype[Int, Pure]
    type EarlyPages = EarlyPages.T
    object EarlyPages extends Newtype[Int, Pure]
    type PageScanMin = PageScanMin.T
    object PageScanMin extends Newtype[Int, Pure]

  private val PageName = """^fig-(\d{1,5})-\d+(?:-\d+)?\.[A-Za-z0-9]+$""".r
  private val SeqName = """^image_(\d{1,7})(?:_.*)?\.[A-Za-z0-9]+$""".r

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def page(name: Figure.Name): Option[Page] = name.value match
    case PageName(p) => p.toIntOption.map(Page(_))
    case _           => None

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def order(name: Figure.Name): Option[Order] = page(name)
    .map(p => Order(p.value))
    .orElse(name.value match
      case SeqName(n) => n.toIntOption.map(Order(_))
      case _          => None)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pageScanSizes(figs: List[Figure], rules: Rules): Set[(Figure.Width, Figure.Height)] =
    val portrait = figs.flatMap(f =>
      for
        w <- f.width; h <- f.height
        if w.value > 0 && h.value.toDouble / w.value >= 1.2 && h.value.toDouble / w.value <= 1.6
      yield (w, h)
    )
    def near(a: (Figure.Width, Figure.Height), b: (Figure.Width, Figure.Height)) =
      math.abs(a._1.value - b._1.value) <= a._1.value * 0.02 && math.abs(a._2.value - b._2.value) <= a._2.value * 0.02
    portrait.distinct.filter(s => portrait.count(near(s, _)) >= rules.pageScanMin.value.max(2)).toSet

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def reject(f: Figure, rules: Rules, scans: Set[(Figure.Width, Figure.Height)] = Set.empty): Option[Rejection] =
    (f.width, f.height) match
      case (Some(w), Some(h)) if w.value > 0 && h.value > 0 =>
        val aspect = math.max(w.value, h.value).toDouble / math.min(w.value, h.value)
        if aspect > rules.maxAspect.value then Some(Rejection("a strip"))
        else if math.min(w.value, h.value) < rules.minSide.value then Some(Rejection("too small"))
        else if w.value.toLong * h.value < rules.minArea.value then Some(Rejection("too small"))
        else if f.refs.value > rules.maxRefs.value then Some(Rejection("repeated in the text"))
        else if scans.contains((w, h)) then Some(Rejection("a page scan"))
        else None
      case _ => Some(Rejection("no size"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def score(f: Figure, rules: Rules): Score =
    val area = f.width.fold(0)(_.value).toDouble * f.height.fold(0)(_.value)
    val early = page(f.name) match
      case Some(p) => p.value <= rules.earlyPages.value
      case None    => f.firstAt.forall(_.value <= 1.0 / 3)
    Score(if early then area else area / 2)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def choose(figs: List[Figure], rules: Rules): Option[Figure] =
    val scans = pageScanSizes(figs, rules)
    figs
      .filter(reject(_, rules, scans).isEmpty)
      .sortBy(f =>
        (-score(f, rules).value, order(f.name).fold(Int.MaxValue)(_.value), f.firstAt.fold(1.0)(_.value), f.name.value)
      )
      .headOption

  private val AssetLink = """assets/([A-Za-z0-9._-]+)""".r

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def refs(body: ConvertedText): Map[Figure.Name, (Figure.Refs, Figure.FirstAt)] =
    if body.value.isEmpty then Map.empty
    else
      val len = body.value.length.toDouble
      AssetLink
        .findAllMatchIn(body.value)
        .toList
        .groupBy(_.group(1))
        .view
        .map((name, ms) => Figure.Name(name) -> (Figure.Refs(ms.size), Figure.FirstAt(ms.map(_.start).min / len)))
        .toMap

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  def withRefs(figs: List[Figure], body: ConvertedText): List[Figure] =
    val r = refs(body)
    figs.map(f =>
      r.get(f.name).fold(f.copy(refs = Figure.Refs(0), firstAt = None))((n, at) => f.copy(refs = n, firstAt = Some(at)))
    )
