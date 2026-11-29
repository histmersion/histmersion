package com.histmersion
package web.map

import org.scalajs.dom

import scala.collection.mutable
import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

object ClusterMotion:
  val Ms = 250

  val Pending = "hd-cluster-pending"

  def origin(places: Seq[(ScreenPt.X, ScreenPt.Y)]): Option[(ScreenPt.X, ScreenPt.Y)] =
    places.distinct match
      case Seq(one) => Some(one)
      case _        => None

  def merges(ks: Seq[Clustering.GroupKey], target: Seq[Clustering.GroupKey]): Boolean =
    target.size > ks.size && ks.forall(target.contains)

  final case class Slide(marker: DomMarker, from: (ScreenPt.X, ScreenPt.Y), to: (ScreenPt.X, ScreenPt.Y))

  def within(drawnBefore: Int, drawnAfter: Int, max: Int): Boolean =
    drawnBefore <= max && drawnAfter <= max

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def slideAll(slides: List[Slide]): Unit =
    slides.foreach { sl =>
      val ghost = sl.marker.el.classList.contains("hd-cluster-ghost")
      val (dx, dy) =
        if ghost then (sl.to._1.value - sl.from._1.value, sl.to._2.value - sl.from._2.value)
        else (sl.from._1.value - sl.to._1.value, sl.from._2.value - sl.to._2.value)
      sl.marker.el.style.setProperty("--move-x", s"${dx}px")
      sl.marker.el.style.setProperty("--move-y", s"${dy}px")
      sl.marker.el.classList.add("hd-cluster-move")
    }
    if slides.nonEmpty then
      dom.window.setTimeout(() => slides.foreach(_.marker.el.classList.remove("hd-cluster-move")), Ms + 70)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def arrive(m: DomMarker): Unit =
    m.el.classList.add("hd-cluster-arrive")
    dom.window.setTimeout(() => m.el.classList.remove("hd-cluster-arrive"), Ms + 70)
