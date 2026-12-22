package com.histmersion
package web.layout

import api.kernel.style.Class
import kernel.Newtype
import web.windows.Px

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.abs

enum Sheet derives CanEqual:
  case Peek, Half, Full

  def key: String = this match
    case Sheet.Peek => "peek"
    case Sheet.Half => "half"
    case Sheet.Full => "full"

  def look: Class = this match
    case Sheet.Peek => Class.SheetPeek
    case Sheet.Half => Class.SheetHalf
    case Sheet.Full => Class.SheetFull

  def next: Sheet = this match
    case Sheet.Peek => Sheet.Half
    case Sheet.Half => Sheet.Full
    case Sheet.Full => Sheet.Peek

  def raised: Sheet = this match
    case Sheet.Peek              => Sheet.Half
    case Sheet.Half | Sheet.Full => this

  def handleLabel: String = this match
    case Sheet.Full              => "Shrink the results"
    case Sheet.Peek | Sheet.Half => "Pull the results up"

object Sheet:
  def keyed(key: String): Option[Sheet] = values.find(_.key == key)

  type Share = Share.T

  object Share extends Newtype[Double, Pure]:
    def of(part: Px, whole: Px): Share =
      carry(unwrap(lift.carried[Px, Pure](part)) / unwrap(lift.carried[Px, Pure](whole)))

    def above(pointer: Px, whole: Px): Share = carry(1 - unwrap(of(part = pointer, whole = whole)))

    val half: Share = Share(0.5)

    extension (share: Share) def distance(other: Share): Double = abs(unwrap(share) - unwrap(other))

  final case class Stops(peek: Share, full: Share) derives CanEqual:
    def nearest(released: Share): Sheet =
      Vector(Sheet.Peek -> peek, Sheet.Half -> Share.half, Sheet.Full -> full)
        .minBy((_, at) => at.distance(released))
        ._1

  object Stops:
    def of(peek: Px, fullGap: Px, whole: Px): Stops =
      Stops(peek = Share.of(part = peek, whole = whole), full = Share.above(pointer = fullGap, whole = whole))

  final case class Grip(start: Px, least: Px) derives CanEqual:
    def dragged(to: Px): Boolean = !((to - start).magnitude <= least)

  def live(pointer: Px, whole: Px, peek: Px): Px = (whole - pointer).atLeast(peek)

  def settled(current: Sheet, released: Option[Share], stops: Stops): Sheet =
    released.fold(current.next)(stops.nearest)
