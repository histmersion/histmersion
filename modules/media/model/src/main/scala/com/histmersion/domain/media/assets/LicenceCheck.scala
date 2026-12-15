package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.checks.Rule
import util.data.exchange.Bundle
import util.database.SharedState

import io.github.iltotore.iron.constraint.any.Pure

trait LicenceCheck:
  def gaps: Either[Problems, Vector[LicenceCheck.Gap]]

object LicenceCheck:
  def rule: Rule.Name = Rule.Name("media-licence")

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  def description: Description = Description(
    "stored pictures with no licence, or a provider's picture with no credit line — they cannot be shown as their licence requires; a source's figure is listed as `<citekey>/<name>` (it takes its source's licence with `histmersion media fill-licences` once the source records one), a provider's as `media:<uid>` (re-import it with `histmersion media import wikidata --refresh`); a book cover (Calibre, Open Library) needs a credit line only — it is the publisher's picture of the user's own copy, shown locally and never exported"
  )

  type Item = Item.T
  object Item extends Newtype[String, Pure]
  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  final case class Gap(item: Item, detail: Detail)

  private def ordered(values: Vector[(Option[Asset.Provider], Gap, Id[Asset])]): Vector[Gap] =
    values
      .sortBy { (provider, gap, uid) =>
        (
          provider.isEmpty,
          provider.map(Bundle.Cursor.lift.carried(_)),
          Bundle.Cursor.lift.carried(gap.item),
          uid.toString
        )
      }(using
        Ordering.Tuple4(using
          Ordering.Boolean,
          Ordering.Option(using Bundle.Cursor.codepoint),
          Bundle.Cursor.codepoint,
          Ordering.String
        )
      )
      .map(_._2)

  trait Repository:
    def gaps(using ReadTx): Either[Problems, Vector[Gap]]

  def apply(transactor: Transactor, repository: Repository): LicenceCheck = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends LicenceCheck:
    def gaps: Either[Problems, Vector[Gap]] = transactor.read(repository.gaps)

  final class InMemory[S](state: SharedState[S], memory: AssetService.Memory[S]) extends LicenceCheck:
    def gaps: Either[Problems, Vector[Gap]] = Right(
      ordered(memory.media(state.get()).assets.values.toVector.flatMap { asset =>
        val (provider, item, context) = asset.origin match
          case Asset.Origin.Source(source, _, _) =>
            (None, Text.item(Text.raw(source) + "/" + Text.raw(asset.figure.name)), Text.raw(asset.figure.mime))
          case Asset.Origin.Provider(provider, key, _, _) =>
            (Some(provider), Text.item("media:" + asset.uid.toString), Text.raw(provider) + " " + Text.raw(key))
        val unlicensed = asset.rights.statement.forall(value => Text.raw(value).forall(_ == ' ')) &&
          !provider.exists(value => Set(Asset.Provider("calibre"), Asset.Provider("open-library"))(value))
        val uncredited = provider.nonEmpty && asset.rights.credit.forall(value => Text.raw(value).forall(_ == ' '))
        Option.when(unlicensed || uncredited)(
          (
            provider,
            Gap(
              item,
              Text.detail(
                (Option.when(unlicensed)("no licence").toVector ++ Option.when(uncredited)("no credit line") :+ context)
                  .mkString(" · ")
              )
            ),
            asset.uid
          )
        )
      })
    )

  private object Text extends Newtype[String, Pure]:
    private[LicenceCheck] def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(
      lift.carried(value)
    )
    private[LicenceCheck] def item(value: String): Item = Item.lift.carried(carry(value))
    private[LicenceCheck] def detail(value: String): Detail = Detail.lift.carried(carry(value))
