package com.histmersion
package domain.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type Name = Name.T

object Name extends Newtype[String, Pure]:
  private[media] def from(text: String): Option[Name] = Option.when(text.trim.nonEmpty)(carry(text))

  private[media] def safe(text: String): Name =
    val segment = text.replace('\\', '/').split('/').lastOption.fold("")(identity)
    val cleaned = segment
      .map(c => if c.isLetterOrDigit || "._-".contains(c) then c else '-')
      .mkString
      .replaceAll("^-+|-+$", "")
    carry(if cleaned.isEmpty then "image.png" else cleaned)

  private[media] def text(name: Name): String = unwrap(name)

  def free(name: Name, label: Name, taken: Set[Name]): Name =
    val text = unwrap(name)
    val dot = text.lastIndexOf('.')
    val stem = if dot > 0 then text.take(dot) else text
    val suffix = if dot > 0 then text.drop(dot) else ""
    Iterator
      .from(1)
      .map { ordinal =>
        carry(s"$stem-${unwrap(label)}${if ordinal == 1 then "" else s"-$ordinal"}$suffix")
      }
      .find(candidate => !taken(candidate))
      .getOrElse(name)

  def ordered(names: Vector[Name]): Vector[Name] = names.sortWith { (left, right) =>
    val a = unwrap(left).codePoints().toArray
    val b = unwrap(right).codePoints().toArray
    a.iterator.zip(b.iterator).find((x, y) => x != y).fold(a.length < b.length)((x, y) => x < y)
  }
