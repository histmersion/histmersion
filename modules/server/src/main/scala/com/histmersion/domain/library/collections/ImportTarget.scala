package com.histmersion
package domain.library.collections
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.api.library.Acquire
import com.histmersion.plugin.CollectionItem
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.Title
import com.histmersion.domain.library.Citekey
import com.histmersion.api.library.AuthorName
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Source
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private[collections] enum ImportTarget:
  case Create

  case Update(previous: Option[ImportTarget.Previous])

private[collections] object ImportTarget:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type RomanNumeral = RomanNumeral.T
  object RomanNumeral extends Newtype[String, Pure]
  type Volume = Volume.T
  object Volume extends Newtype[Int, Pure]
  type Previous = Previous.T
  object Previous extends Newtype[String, Pure]
  enum OfExplicit derives CanEqual:
    case Explicit, Implicit
  object OfExplicit extends TwoCases[OfExplicit]:
    extension (ofExplicit: OfExplicit) def ofExplicit: Boolean = ofExplicit == Explicit

  private val VolumeText = """(?i)\b(?:volume\s*|vol\.\s*|vol\s+)([0-9]+|[ivxlc]+)\b""".r

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def volumeOf(title: Title): Option[Volume] =
    VolumeText
      .findFirstMatchIn(title.value)
      .flatMap(m => m.group(1).toIntOption.map(n => Volume(n)).orElse(roman(RomanNumeral(m.group(1)))))
      .filter(_.value > 0)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def roman(s: RomanNumeral): Option[Volume] =
    val v = Map('i' -> 1, 'v' -> 5, 'x' -> 10, 'l' -> 50, 'c' -> 100)
    val ds = s.value.toLowerCase(java.util.Locale.ROOT).toList.map(v)
    Option.when(ds.nonEmpty)(Volume(ds.zipAll(ds.drop(1), 0, 0).map((a, b) => if a < b then -a else a).sum))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def citekeyFor(item: CollectionItem): Either[Problem, Citekey] =
    val title = item.title.fold("")(_.value)
    val generated = Acquire
      .citekey(
        item.authors.map(a => AuthorName(a.value)),
        item.year.map(y => Year(y.value.toLong)),
        Some(com.histmersion.api.library.Title(title))
      )
      .value + volumeOf(Title(title)).fold("")(n => s"_v$n")
    Citekey
      .either(generated)
      .left
      .map(_ =>
        Problem.Unclassified(
          Legacy.Text(s"the generated citekey '$generated' is not a valid citekey — pass --citekey <key>")
        )
      )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def of(ck: Citekey, id: Id, explicit: OfExplicit, existing: Option[Option[Previous]]): Either[Problem, ImportTarget] =
    existing match
      case None                                           => Right(Create)
      case Some(Some(linked)) if linked.value == id.value => Right(Update(None))
      case Some(linked) if explicit.ofExplicit            => Right(Update(linked))
      case Some(linked)                                   =>
        val what = linked.fold("a record that is not linked to Calibre")(l => s"the record of Calibre id $l")
        Left(
          Problem.Unclassified(
            Legacy.Text(
              s"the generated citekey '$ck' is already $what — importing Calibre id $id would merge two " +
                s"works into one record. Pass --citekey <another key> for a separate record, or --citekey $ck " +
                "to import into that record on purpose"
            )
          )
        )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def summary(fromCollection: Option[Source.Summary], current: Option[Source.Summary]): Option[Source.Summary] =
    if current.exists(_.value.trim.nonEmpty) then None else fromCollection
