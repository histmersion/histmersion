package com.histmersion
package web.windows

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.math.max

final case class Windows(placed: Vector[Windows.Placed], top: Windows.Rank, area: Windows.Area) derives CanEqual:
  def keys: Vector[WindowKey] = placed.map(_.key)

  def showing: Vector[Windows.Placed] = placed.filter(_.shown == Windows.Shown.Open)

  def minimised: Vector[Windows.Placed] = placed.filter(_.shown == Windows.Shown.Minimised)

  def uppermost: Option[WindowKey] = showing.maxByOption(_.rank).map(_.key)

  def open(key: WindowKey): Windows =
    if keys.contains(key) then restore(key)
    else
      val rank = top.next
      val frame = Windows.Frame.opening(area, slot = placed.size, key = key)
      Windows(placed :+ Windows.Placed(key, frame, rank, Windows.Shown.Open), rank, area)

  def focus(key: WindowKey): Windows = changed(key)(placed => placed.ranked(top.next))

  def restore(key: WindowKey): Windows = changed(key)(placed => placed.ranked(top.next).shownAs(Windows.Shown.Open))

  def minimise(key: WindowKey): Windows =
    if keys.contains(key) then
      Windows(placed.map(each => if each.key == key then each.shownAs(Windows.Shown.Minimised) else each), top, area)
    else this

  def close(key: WindowKey): Windows = Windows(placed.filterNot(_.key == key), top, area)

  def moveTo(key: WindowKey, left: Px, top: Px): Windows =
    changed(key)(placed => placed.framed(placed.frame.movedTo(left = left, top = top).within(area)))

  def resizeTo(key: WindowKey, width: Px, height: Px): Windows =
    changed(key)(placed => placed.framed(placed.frame.sized(width = width, height = height).within(area)))

  def within(resized: Windows.Area): Windows =
    Windows(placed.map(each => each.framed(each.frame.within(resized))), top, resized)

  def reconciled(wanted: Vector[WindowKey]): Windows =
    @tailrec def opened(windows: Windows, rest: List[WindowKey]): Windows = rest match
      case key :: later => opened(windows.open(key), later)
      case Nil          => windows
    val kept = Windows(placed.filter(each => wanted.contains(each.key)), top, area)
    opened(kept, wanted.distinct.filterNot(kept.keys.contains).toList)

  private def changed(key: WindowKey)(change: Windows.Placed => Windows.Placed): Windows =
    placed.find(_.key == key) match
      case Some(found) =>
        val replaced = change(found)
        Windows(placed.map(each => if each.key == key then replaced else each), replaced.rank.atLeast(top), area)
      case None => this

object Windows:
  def none(area: Area): Windows = Windows(Vector.empty, Rank.first, area)

  type Rank = Rank.T

  object Rank extends Newtype[Int, Pure]:
    def first: Rank = carry(0)

    extension (rank: Rank)
      def next: Rank = carry(unwrap(rank) + 1)
      def atLeast(other: Rank): Rank = carry(max(unwrap(rank), unwrap(other)))

  enum Shown derives CanEqual:
    case Open, Minimised

  final case class Area(width: Px, height: Px) derives CanEqual

  final case class Frame(left: Px, top: Px, width: Px, height: Px) derives CanEqual:
    def movedTo(left: Px, top: Px): Frame = Frame(left = left, top = top, width = width, height = height)

    def sized(width: Px, height: Px): Frame = Frame(left = left, top = top, width = width, height = height)

    def within(area: Area): Frame =
      val fittedWidth = width.clamped(floor = Frame.minWidth, ceiling = area.width.atLeast(Frame.minWidth))
      val fittedHeight = height.clamped(floor = Frame.minHeight, ceiling = area.height.atLeast(Frame.minHeight))
      Frame(
        left = left.clamped(floor = Px.of(0), ceiling = (area.width - fittedWidth).atLeast(Px.of(0))),
        top = top.clamped(floor = Px.of(0), ceiling = (area.height - fittedHeight).atLeast(Px.of(0))),
        width = fittedWidth,
        height = fittedHeight
      )

  object Frame:
    def minWidth: Px = Px.of(300)
    def minHeight: Px = Px.of(200)
    private def maxWidth: Px = Px.of(780)
    private def maxHeight: Px = Px.of(600)
    private def cascadeStep: Px = Px.of(28)
    private def cascadeSlots: Int = 5

    private def mergeMaxWidth: Px = Px.of(1500)
    private def mergeMaxHeight: Px = Px.of(1000)

    def opening(area: Area, slot: Int, key: WindowKey): Frame =
      val offset = cascadeStep.scaled((slot % cascadeSlots).toDouble)
      if key == WindowKey.Merge || key == WindowKey.Floor then
        val width = area.width.scaled(0.94).atMost(mergeMaxWidth)
        val height = area.height.scaled(0.88).atMost(mergeMaxHeight)
        val centred = ((area.width - width).scaled(0.5) + offset).atLeast(Px.of(8))
        Frame(left = centred, top = Px.of(30) + offset, width = width, height = height).within(area)
      else
        val width = area.width.scaled(0.7).atMost(maxWidth)
        val height = area.height.scaled(0.75).atMost(maxHeight)
        val centred = (area.width - width).scaled(0.5) + offset
        Frame(left = centred, top = Px.of(60) + offset, width = width, height = height).within(area)

  final case class Placed(key: WindowKey, frame: Frame, rank: Rank, shown: Shown) derives CanEqual:
    def ranked(raised: Rank): Placed = Placed(key, frame, raised, shown)
    def shownAs(state: Shown): Placed = Placed(key, frame, rank, state)
    def framed(moved: Frame): Placed = Placed(key, moved, rank, shown)
