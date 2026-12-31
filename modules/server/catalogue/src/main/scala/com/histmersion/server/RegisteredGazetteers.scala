package com.histmersion
package server

import config.plugins.PluginsConfig
import domain.catalogue.gazetteer.{Gazetteer, GazetteerService}
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import plugin.api.{GazetteerPlace, Plugin, Registry}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.plugins.{Keyring, PluginSet}
import util.plugins.guard.{GrantedHttp, Guarded}
import util.runtime.Live

import org.ekrich.config.ConfigFactory

import scala.annotation.tailrec

final class RegisteredGazetteers(
    plugins: Live[PluginSet],
    guarded: Guarded,
    http: Http^,
    gazetteer: GazetteerService,
    batch: GazetteerService.BatchSize
) extends Gazetteer.Contributions:
  def sources: Either[Problems, Vector[Gazetteer.Contributions.Source]] =
    val described = plugins.current.gazetteers.map { contribution =>
      guarded.gazetteer(contribution).describe.map { info =>
        Gazetteer.Contributions.Source(
          key = Gazetteer.SourceInfo.Key.lift.carried(contribution.id),
          title = Gazetteer.SourceInfo.Title.lift.carried(info.title),
          licence = Gazetteer.SourceInfo.Licence.lift.carried(info.rights.licence),
          citation = Gazetteer.SourceInfo.Citation.lift.carried(info.rights.credit)
        )
      }
    }
    described.collectFirst { case Left(problems) => problems }.toLeft(described.collect { case Right(info) => info })

  def fetch(source: Gazetteer.SourceKey, apply: GazetteerService.LoadApply)(using
      Creator,
      Granted.CatalogueWrite
  ): Either[Problems, Gazetteer.ImportResult] =
    val generation = plugins.current
    val id = Registry.Id.lift.carried(source)
    generation.gazetteers
      .find(_.id == id)
      .toRight(
        NonEmptyVector.one(
          GazetteerService.Problem.UnknownSource(GazetteerService.Problem.Text.lift.carried(source), Vector.empty)
        )
      )
      .flatMap { contribution =>
        val info = generation.plugins.find(_.info.id == contribution.plugin).map(_.info)
        val grants =
          info.toRight(NonEmptyVector.one(PluginSet.Problem.NotInstalled(contribution.plugin))).flatMap { found =>
            PluginsConfig.of(ConfigFactory.empty, Map.empty).grants(found, getClass.getClassLoader)
          }
        grants.flatMap { granted =>
          val keyring = Keyring(contribution.plugin)
          keyring.settle(generation)
          val report = guarded.gazetteer(contribution).read(GrantedHttp(granted, keyring, http))
          report.failure
            .orElse(NonEmptyVector.from(report.refused.flatMap(_.toVector)))
            .toLeft(report.accepted)
            .flatMap { places =>
              val records = places.map(RegisteredGazetteers.record)
              val key = Gazetteer.SourceInfo.Key.lift.carried(id)
              val version =
                Gazetteer.LoadCounts.Version.lift.carried(info.map(_.version).getOrElse(Plugin.Info.Version("unknown")))
              @tailrec def load(pending: List[Vector[Gazetteer.GazRecord]], counts: Gazetteer.LoadCounts)
                  : Either[Problems, Gazetteer.LoadCounts] = pending match
                case Nil           => Right(counts)
                case group :: rest =>
                  gazetteer.importBatch(key, version, group, apply) match
                    case Left(problems) => Left(problems)
                    case Right(loaded)  => load(rest, counts + loaded)
              for
                _ <- gazetteer.beginImport(key, apply)
                loaded <- load(records.grouped(batch.shown.toInt).toList, Gazetteer.LoadCounts(key, version))
                _ <- gazetteer.sweepImport(key, version, apply)
                relations <- gazetteer.importRelations(key, records, apply)
              yield Gazetteer.ImportResult(
                places = loaded.records,
                names = loaded.namesAdded,
                relations = relations.relations,
                failed = loaded.skipped ++ relations.failed
              )
            }
        }
      }

object RegisteredGazetteers:
  private def record(place: GazetteerPlace): Gazetteer.GazRecord =
    val span = Place.Period(
      start = place.period.flatMap(p => Year.fromLong(p.start.plain.toLong).toOption),
      end = place.period.flatMap(p => Year.fromLong(p.end.plain.toLong).toOption)
    )
    Gazetteer.GazRecord(
      ref = Gazetteer.GazRecord.Ref.lift.carried(place.id),
      own = None,
      placeId = Place.Id.lift.carried(place.id),
      label = Gazetteer.GazRecord.Label.lift.carried(place.label),
      kind = Gazetteer.GazRecord.Kind.lift.carried(place.kind),
      geometry =
        place.geometry.map(g => Gazetteer.GazGeometry.GeoJson(Gazetteer.GazGeometry.GeoJson.Text.lift.carried(g))),
      span = span,
      names = place.names.map(name =>
        Gazetteer
          .GazName(
            Gazetteer.GazName.Name.lift.carried(name.name),
            Option.when(name.lang.plain.trim.nonEmpty)(Gazetteer.GazName.Lang.lift.carried(name.lang)),
            span
          )
      ),
      links = Vector.empty,
      relations = place.relations.map(r => Gazetteer.GazRecord.Relation(Place.Id.lift.carried(r.parentId))),
      source = place.source.map(Gazetteer.GazRecord.Source.lift.carried(_)),
      properties = place.properties.map(Gazetteer.GazRecord.Properties.lift.carried(_)),
      descriptions = Vector.empty,
      itemClass = None
    )
