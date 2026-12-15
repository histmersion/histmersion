package com.histmersion
package domain.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type Name = Name.T

object Name extends Newtype[String, Pure]:
  def sanitized(name: Name): Name = safe(unwrap(name))

  private[media] def from(text: String): Option[Name] = Option.when(text.trim.nonEmpty)(carry(text))

  private[media] def safe(text: String): Name =
    val segment = text.replace('\\', '/').split('/').lastOption.fold("")(identity)
    val cleaned = segment
      .map(c => if c.isLetterOrDigit || "._-".contains(c) then c else '-')
      .mkString
      .replaceAll("^-+|-+$", "")
    carry(if cleaned.isEmpty then "image.png" else cleaned)

  private[media] def text(name: Name): String = unwrap(name)

  private[media] def calibre(key: Asset.Key, extension: Name): Name =
    providerSafe(s"cover-calibre-${unwrap(Name.lift.carried(key))}.${unwrap(extension)}")

  private[media] def coverThumbnail(key: Asset.Key): Name = carry(s"cover-${unwrap(Name.lift.carried(key))}")

  private[media] def provider(provider: Asset.Provider, key: Asset.Key, title: Name): Name =
    val joined = s"${unwrap(Name.lift.carried(provider))}-${unwrap(Name.lift.carried(key))}-${unwrap(title)}"
    providerSafe(joined)

  private[media] def own(key: Asset.Key): Name = providerSafe(unwrap(Name.lift.carried(key)))

  private[media] def importThumbnail(key: Asset.Key): Name = carry(s"${unwrap(own(key))}.jpg")

  private def providerSafe(joined: String): Name =
    val safe = joined
      .stripPrefix("File:")
      .trim
      .map { character =>
        if character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z' ||
          character >= '0' && character <= '9' || "._-".contains(character)
        then character
        else '_'
      }
      .mkString
      .replaceAll("_+", "_")
    carry(if safe.isEmpty then "file" else safe.take(180))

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
