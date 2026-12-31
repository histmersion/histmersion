package com.histmersion
package server.views

import api.catalogue.events.Event as WireEvent
import api.catalogue.pictures.CardPicture as WirePicture
import api.catalogue.places.Place as WirePlace
import api.library.sources.Source as WireSource
import api.media.assets.Asset as WireAsset
import api.media.pictures.Picture
import config.media.CardConfig
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, CardPicture, CardService, PictureTarget}
import operations.registry.Presentation
import util.database.SharedTransactor
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

final class PictureViews(cards: CardService, settings: Live[CardConfig], transactions: SharedTransactor):
  private def shown(target: PictureTarget): Either[Problems, Vector[WirePicture]] =
    val current = settings.current
    cards.cards(target, current.sameSiteKm, current.cardPictures).map(_.map(PictureViews.wire))

  def places: Presentation[WirePlace.Detail] = projection(found =>
    if found.counts.isEmpty then Right(found)
    else
      shown(PictureTarget.Place(PictureTarget.Id.lift.carried(found.place.id))).map(pictures =>
        found.modify(_.media).setTo(pictures)
      )
  )

  def events: Presentation[WireEvent.Entry] = projection(found =>
    shown(PictureTarget.Event(PictureTarget.Id.lift.carried(found.event.id))).map(pictures =>
      found.modify(_.media).setTo(pictures)
    )
  )

  def sources: Presentation[WireSource.Shown] = projection(found =>
    shown(PictureTarget.Source(Asset.Source.lift.carried(found.source.citekey))).map(pictures =>
      found.modify(_.illustration).setTo(pictures.headOption)
    )
  )

  private def projection[A](enrich: A -> Either[Problems, A]): Presentation[A] = new Presentation[A]:
    def read(load: => Either[Problems, A]): Either[Problems, A] = transactions.readOnly(load.flatMap(enrich))
    def write(load: => Either[Problems, A]): Either[Problems, A] = transactions.atomically(load.flatMap(enrich))

object PictureViews:
  def wire(card: CardPicture): WirePicture =
    val page = card.picture.origin match
      case Asset.Origin.Source(_, page, _)      => page
      case Asset.Origin.Provider(_, _, page, _) => page
    card
      .into[WirePicture]
      .withFieldComputed(_.uid, value => WirePicture.Uid.lift.carried(value.picture.uid))
      .withFieldComputed(_.width, value => value.picture.width.map(WirePicture.Width.lift.carried(_)))
      .withFieldComputed(_.height, value => value.picture.height.map(WirePicture.Height.lift.carried(_)))
      .withFieldComputed(_.license, value => value.picture.rights.statement.map(WirePicture.License.lift.carried(_)))
      .withFieldComputed(_.licenseUrl, value => value.picture.rights.url.map(WirePicture.Url.lift.carried(_)))
      .withFieldConst(
        _.url,
        WirePicture.Url.lift.carried(Picture.Url.thumbnail(WireAsset.Uid.lift.carried(card.picture.uid)))
      )
      .withFieldConst(
        _.credit,
        card.picture.rights.credit.fold(WirePicture.Credit(""))(WirePicture.Credit.lift.carried(_))
      )
      .withFieldConst(_.sourceUrl, page.map(WirePicture.Url.lift.carried(_)))
      .transform
