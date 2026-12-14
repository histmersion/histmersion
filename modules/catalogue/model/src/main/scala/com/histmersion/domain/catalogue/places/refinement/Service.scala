package com.histmersion
package domain.catalogue.places.refinement

import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.SharedState

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*

import java.util.Locale

import scala.util.Try

trait Service:
  def pending(refresh: SiteType.Refresh = SiteType.Refresh.Reuse)(using
      Granted.CatalogueWrite
  ): Either[Problems, Vector[SiteType.Pending]]
  def setTypes(results: Vector[SiteType.Result])(using Granted.CatalogueWrite): Either[Problems, Unit]

object Service:
  trait Repository:
    def pending(refresh: SiteType.Refresh)(using ReadTx): Either[Problems, Vector[SiteType.Pending]]
    def setTypes(results: Vector[SiteType.Result])(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository): Service = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends Service:
    def pending(refresh: SiteType.Refresh)(using Granted.CatalogueWrite): Either[Problems, Vector[SiteType.Pending]] =
      transactor.read(repository.pending(refresh))
    def setTypes(results: Vector[SiteType.Result])(using Granted.CatalogueWrite): Either[Problems, Unit] =
      transactor.write(repository.setTypes(results))

  final class InMemory(state: SharedState[CatalogueState]) extends Service:
    def pending(refresh: SiteType.Refresh)(using Granted.CatalogueWrite): Either[Problems, Vector[SiteType.Pending]] = {
      val snapshot = state.get()
      Right(
        snapshot.places.valuesIterator
          .filter { place =>
            Place.Id.rawOf(place.id).matches("wikidata_q[1-9][0-9]*") &&
            place.importSource.exists(source => Place.ImportSource.rawOf(source) == "wikidata") &&
            (refresh == SiteType.Refresh.Refresh || place.siteTypeAsked == Place.Asked.Never) &&
            (snapshot.placements.iterator.map(_._2).contains(place.id) || snapshot.mediaSites.contains(place.id))
          }
          .toVector
          .sortBy(place => Place.Id.rawOf(place.id))
          .map { place =>
            val imported = place.properties.flatMap(properties =>
              Try(readFromString[Json](Place.Properties.rawOf(properties))).toOption
                .flatMap(_.asObject)
                .flatMap(_("class"))
                .flatMap(_.asString)
                .map(SiteType.Item.lifted)
            )
            SiteType.Pending(
              place.id,
              SiteType.Item.lifted(Place.Id.rawOf(place.id).drop(9).toUpperCase(Locale.ROOT)),
              imported
            )
          }
      )
    }

    def setTypes(results: Vector[SiteType.Result])(using Granted.CatalogueWrite): Either[Problems, Unit] =
      state.joined {
        val _ = CatalogueState.updated(state)((snapshot: CatalogueState) =>
          snapshot
            .modify(_.places)
            .using { places =>
              val updates = results.map(result => result.id -> result).toMap
              places.map { (id, place) =>
                id -> updates
                  .get(id)
                  .filter(_ => place.importSource.exists(source => Place.ImportSource.rawOf(source) == "wikidata"))
                  .fold(place)(result =>
                    place
                      .modify(_.siteType)
                      .setTo(result.kind.map(kind => Place.Entry.SiteType.lift.carried(kind.wire)))
                      .modify(_.siteTypeAsked)
                      .setTo(Place.Asked.Asked)
                  )
              }
            }
        )
        Right(())
      }
