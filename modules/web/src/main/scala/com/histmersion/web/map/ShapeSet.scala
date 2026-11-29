package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
trait ShapeSet:
  def id: NoMap.Shapes.Id

  def set(shapes: Seq[ShapeFeature]): Unit

  def restyle(id: ShapeFeature.Id, colour: ShapeFeature.Colour, alpha: ShapeFeature.Alpha): Unit
  def clear(): Unit = set(Nil)

  def ids: Seq[ShapeFeature.Id]

  def uploads: ShapeSet.UploadCount = ShapeSet.UploadCount(0)

  def styleOf(id: ShapeFeature.Id): Option[(ShapeStyle.Colour, ShapeFeature.Alpha)] = None

object ShapeSet:
  type UploadCount = UploadCount.T
  object UploadCount extends Newtype[Int, Pure]
