package com.histmersion
package server

import domain.automation.goals.StoredGoal
import domain.automation.subjects.Goal
import domain.automation.worklists.QueueItem
import domain.catalogue.events.Event
import domain.catalogue.periods.{Dataset, HistoricalPeriod}
import domain.catalogue.places.Place
import domain.catalogue.stored.exchange.{EventLine, PeriodLine, PlaceLine}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.sources.{Put, Samples}
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, History, Kind, PlanRelabels, Span}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import munit.FunSuite

import java.util.UUID

final class HistoryNamesContractSuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, rows, Twin}

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def put: Put = Samples.bare
    .into[Put]
    .withFieldComputed(_.status, value => Some(value.status))
    .withFieldConst(_.body, None)
    .withFieldConst(
      _.findings,
      Vector(Finding.Input(Finding.Claim("history finding"), None, None, None, None, Vector.empty, None, None))
    )
    .withFieldConst(_.edges, Vector.empty)
    .transform

  Twin.values.foreach { twin =>
    test(s"${twin.label}: history labels come from current native owners and retain Unicode character budgets"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      val site = Samples.site
      fixture(twin, site, "merge-history-names") { world =>
        val source = accepted(world.sources.put(Citekey("source2000_history"), put, summon[Creator]))
        val _ = accepted(
          world.sources
            .rename(citekey = Citekey("source2000_history"), to = Citekey("source2001_history"), summon[Creator])
        )
        val findings = accepted(world.sources.findings(Citekey("source2001_history")))
        assertEquals(findings.size, 1)
        val _ = accepted(
          world.places.add(
            Place.Add(
              Place.Id("history_site"),
              Place.Label("A site"),
              Place.Kind("site"),
              Place.Point(lat = Place.Lat(40d), lon = Place.Lon(34d)),
              Place.Source("survey"),
              Vector.empty,
              None,
              None
            )
          )
        )
        val _ = accepted(world.places.rename(from = Place.Id("history_site"), to = Place.Id("history_site_now")))
        val period = HistoricalPeriod(
          HistoricalPeriod.Id("history_period"),
          HistoricalPeriod.Label("Period"),
          None,
          accepted(Span.from(start = None, end = Some(Year(-1100L)))),
          None,
          None,
          None
        )
        val _ = accepted(world.periods.write(Vector(period), Dataset.Local))
        val event = Event.Id("history_event")
        val _ = accepted(
          world.events.put(
            event,
            Event.Put(
              Event.Label("Event"),
              Event.Kind("battle"),
              Event.TimeSpan(
                notBefore = Some(Year(-1300L)),
                beginBy = None,
                endFrom = None,
                notAfter = Some(Year(-1290L))
              ),
              Event.Historicity("attested"),
              None,
              None,
              None,
              None,
              None,
              None,
              Vector.empty,
              Vector.empty,
              Vector.empty
            )
          )
        )
        val mark = Carried.Site(site.clock, site.ids, site.origin).fresh(summon[Creator])
        val goal = StoredGoal(
          Goal(Goal.Slug("history-old"), Goal.Title("History"), Goal.Status.Planned),
          mark,
          mark.updated,
          None,
          Vector.empty,
          Vector.empty,
          None,
          None,
          None,
          None,
          None,
          Vector.empty,
          Vector.empty
        )
        val _ = accepted(world.historical.goals.put(goal, None))
        val _ = accepted(world.historical.goals.rename(mark.uid, Goal.Slug("history-now"), mark.updated))
        val queued = accepted(world.historical.queue.add(QueueItem.Add(QueueItem.List.Tasks, Raw.queue, None, None)))
        val places = rows(world.carried, Kind.Place.entry, Bundle.Scope(None)).map(row =>
          readFromString[PlaceLine](Raw.text(row.payload))
        )
        val periods = rows(world.carried, Kind.Period.entry, Bundle.Scope(None)).map(row =>
          readFromString[PeriodLine](Raw.text(row.payload))
        )
        val events = rows(world.carried, Kind.Event.entry, Bundle.Scope(None)).map(row =>
          readFromString[EventLine](Raw.text(row.payload))
        )
        val expected = Map(
          History.Key(Kind.Source, source.uid) -> PlanRelabels.Label("source2001_history"),
          History.Key(Kind.Goal, mark.uid) -> PlanRelabels.Label("history-now"),
          History.Key(Kind.QueueItem, queued.mark.uid) -> Raw.prefix
        ) ++ findings.map(value => History.Key(Kind.Finding, value.uid) -> PlanRelabels.Label.lift.carried(value.id)) ++
          places.map(value => History.Key(Kind.Place, value.uid) -> PlanRelabels.Label("history_site_now")) ++
          periods.map(value => History.Key(Kind.Period, value.uid) -> PlanRelabels.Label("history_period")) ++
          events.map(value => History.Key(Kind.Event, value.uid) -> PlanRelabels.Label("history_event"))
        assertEquals(places.size -> periods.size -> events.size, (1 -> 1) -> 1)
        val silent = Set(
          History.Key(Kind.ArticleVersion, source.uid),
          History.Key(Kind.Attestation, source.uid),
          History.Key(Kind.AssetLink, source.uid)
        )
        assertEquals(accepted(world.historical.names.names(expected.keySet ++ silent)), expected)
        assertEquals(accepted(world.historical.names.names(Set.empty)), Map.empty)
        assertEquals(accepted(world.historical.names.names(Set(History.Key(Kind.Finding, source.uid)))), Map.empty)
        assertEquals(accepted(world.historical.names.target(History.Reference("source2000_history"))), Some(source.uid))
        assertEquals(accepted(world.historical.names.target(History.Reference("absent2000_key"))), None)
        assertEquals(
          accepted(world.historical.names.target(History.Reference("00000000-0000-0000-0000-000000000001"))),
          Some(Id.of[Record](UUID(0L, 1L)))
        )
        val refusal: Either[Problems, Unit] = Left(NonEmptyVector.one(Origin.Problem.Unset))
        assertEquals(
          world.transaction.atomically {
            for
              _ <- world.historical.goals.rename(mark.uid, Goal.Slug("temporary"), mark.updated)
              found <- world.historical.names.names(Set(History.Key(Kind.Goal, mark.uid)))
              _ = assertEquals(found, Map(History.Key(Kind.Goal, mark.uid) -> PlanRelabels.Label("temporary")))
              _ <- refusal
            yield ()
          },
          refusal
        )
        assertEquals(accepted(world.historical.names.names(expected.keySet)), expected)
      }
  }

  private object Raw extends Newtype[String, Pure]:
    def text(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def queue: QueueItem.Text = QueueItem.Text.lift.carried(carry("😀" * 61))
    def prefix: PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry("😀" * 60))
