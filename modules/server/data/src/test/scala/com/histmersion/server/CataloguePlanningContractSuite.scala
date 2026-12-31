package com.histmersion
package server

import config.data.MergeConfig
import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.catalogue.periods.{Dataset, HistoricalPeriod}
import domain.catalogue.places.Place
import domain.catalogue.stored.exchange.{AttestationLine, EventLine, PeriodLine, PlaceLine}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.data.LibraryProtocol
import domain.library.sources.{Body, Put, Samples, Source, SourceService}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  Carried,
  Diff3,
  Kind,
  ManifestEncoding,
  MergePlanner,
  MergeRule,
  PlanMerge,
  PlanQuestions,
  Span
}
import util.data.registry.Registry
import util.database.{DatabaseProblem, Schema}
import util.identity.{Ids, Origin, Record}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.nio.charset.StandardCharsets.UTF_8
import java.util.{SplittableRandom, UUID}

import scala.util.Random

final class CataloguePlanningContractSuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, rows, Twin, World}

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def site(seed: Long): SourceService.Site =
    Samples.site.modify(_.ids).setTo(Ids(Samples.site.clock, SplittableRandom(seed)))
  private def entries(world: World^): Vector[PlanMerge.Entry] = carried(world.carried) ++ carried(world.library)
  private def carried(binding: Carried): Vector[PlanMerge.Entry] = binding.entries.flatMap(entry =>
    rows(binding, entry.name, Bundle.Scope(None)).map(row =>
      PlanMerge.Entry(entry.name, accepted(codec.stamped(entry, row.payload, Bundle.File.Lines(1))))
    )
  )

  private def request(work: World^): MergePlanner.Request = MergePlanner.Request(
    Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 77L)),
      Bundle.Instance(Id.of[Origin](UUID(0L, 88L)), Some(Origin.Label("work"))),
      since = None,
      asOf = None,
      Vector.empty,
      Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
      Bundle.Reference(
        places = Bundle.Reference.Count(0),
        placesDigest = None,
        periods = Bundle.Reference.Count(0),
        periodsDigest = None
      )
    ),
    entries(work),
    Vector.empty,
    None,
    MergeConfig
      .read(
        ConfigFactory
          .parseResources("reference.conf")
          .getConfig("histmersion.merge")
          .resolve()
          .atPath("histmersion.merge")
      )
      .fold(error => fail(error.toString), identity),
    accepted(work.sources.citekeys)
      .flatMap(key => accepted(work.sources.scan(key)))
      .map(body => codec.sha256(Text.bytes(body)) -> Diff3.Text.lift.carried(body))
      .toMap
  )

  private def planner(home: World^): MergePlanner^ =
    val registry = Registry
      .from(Vector(CatalogueProtocol.contribution, LibraryProtocol.contribution))
      .fold(error => fail(error.toString), identity)
    val foundation = new MergeRule.Set.Foundation:
      def detached: Either[Problems, MergeRule.Set.Base] =
        for
          keys <- home.sources.citekeys
          known <- home.sources.known(keys.toSet, Set.empty)
        yield MergeRule.Set.Base(
          Bundle.Instance(TestComposition.origin, Some(Origin.Label("home"))),
          Map.empty,
          Map.empty,
          Set.empty,
          known.sources.map(_.uid).toSet,
          Map.empty,
          Vector.empty
        )
    val snapshots = accepted(MergeRule.Set.of(registry, Vector(home.carried, home.library), foundation))
    home.planning match
      case Some(state) => MergePlanner.InMemory(state, snapshots)
      case None        => MergePlanner(home.transaction, snapshots)

  private def period(id: HistoricalPeriod.Id, label: HistoricalPeriod.Label): HistoricalPeriod = HistoricalPeriod(
    id,
    label,
    None,
    accepted(Span.from(start = Some(Year(-1600L)), end = Some(Year(-1100L)))),
    None,
    None,
    None
  )
  private def place(id: Place.Id): Place.Add = Place.Add(
    id,
    Place.Label("The mound"),
    Place.Kind("site"),
    Place.Point(lat = Place.Lat(40d), lon = Place.Lon(34d)),
    Place.Source("fixture"),
    Vector.empty,
    None,
    None
  )
  private def event(place: Option[Place.Id]): Event.Put = Event.Put(
    Event.Label("A siege"),
    Event.Kind("siege"),
    Event.TimeSpan(notBefore = Some(Year(-1300L)), beginBy = None, endFrom = None, notAfter = Some(Year(-1290L))),
    Event.Historicity.Attested,
    geometry = None,
    placeId = place,
    parentId = None,
    description = None,
    citekey = None,
    scale = None,
    Vector.empty,
    Vector.empty,
    Vector.empty
  )

  private def source(body: Body.Text): Put = Samples.bare
    .into[Put]
    .withFieldComputed(_.status, value => Some(value.status))
    .withFieldConst(_.doi, Some(Source.Doi("10.9999/catalogue-anchors")))
    .withFieldConst(_.body, Some(body))
    .withFieldConst(_.findings, Vector.empty)
    .withFieldConst(_.edges, Vector.empty)
    .transform

  Twin.values.foreach { twin =>
    test(s"${twin.label}: an absent optional event target remains a detached reference for omission"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(53L), "m8_catalogue_optional_edges") { home =>
        fixture(Twin.Memory, site(59L)) { work =>
          val _ = accepted(work.events.put(Event.Id("incoming"), event(None)))
          val asked = request(work)
          val unknown = Id.of[Record](UUID(0L, 222L))
          val definition = work.carried.entries.find(_.record.contains(Kind.Event)).get
          val altered = asked
            .modify(_.entries)
            .using(
              _.map(row =>
                if row.name == Kind.Event.entry then
                  val dto = readFromString[EventLine](Text.raw(row.payload))
                    .modify(_.edges)
                    .setTo(
                      Vector(
                        EventLine
                          .Edge(unknown, Event.Edge.Kind("before"), Event.Citekey("unresolved2000_literal"), None, None)
                      )
                    )
                  PlanMerge.Entry(
                    row.name,
                    accepted(codec.stamped(definition, Text.payload(writeToString(dto)), Bundle.File.Lines(1)))
                  )
                else row
              )
            )
          val before = entries(home) -> entries(work)
          val result = accepted(planner(home).plan(altered)(using readGrant))
          assertEquals(result.problems, Vector.empty)
          assertEquals(result.omitted.map(_.target), Vector(unknown))
          val planned =
            result.lines.find(_.kind == Kind.Event).map(row => readFromString[EventLine](Text.raw(row.payload))).get
          assertEquals(planned.edges.map(_.dstUid), Vector(unknown))
          assertEquals(entries(home) -> entries(work), before)
        }
      }

    test(s"${twin.label}: folded event metadata retains the selected side's source UIDs under equal citation text"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(61L), "m8_catalogue_event_sources") { home =>
        fixture(Twin.Memory, site(67L)) { work =>
          val key = Citekey("shared2000_label")
          val left = accepted(
            home.sources.put(key, source(Body.Text("A tower guarded the road beside the sea")), summon[Creator])
          )
          val _ = accepted(
            work.sources.put(
              key,
              source(Body.Text("Smoke rose over the valley beyond the hills"))
                .modify(_.title)
                .setTo(Source.Title("A different work"))
                .modify(_.doi)
                .setTo(Some(Source.Doi("10.9999/other-event-work"))),
              summon[Creator]
            )
          )
          val input = event(None)
            .modify(_.citekey)
            .setTo(Some(Event.Citekey.lift.carried(key)))
            .modify(_.datings)
            .setTo(
              Vector(Event.Dating(Event.Id("both"), Event.Citekey.lift.carried(key), event(None).timeSpan, None, None))
            )
            .modify(_.participants)
            .setTo(
              Vector(
                Event.Participant(
                  Event.Id("both"),
                  Event.Participant.Actor("actor"),
                  Event.Participant.Role("role"),
                  Some(Event.Citekey.lift.carried(key))
                )
              )
            )
          val _ = accepted(home.events.put(Event.Id("both"), input))
          val _ = accepted(work.events.put(Event.Id("both"), input))
          val before = entries(home) -> entries(work)
          val result = accepted(planner(home).plan(request(work))(using readGrant))
          val planned =
            result.lines.find(_.kind == Kind.Event).map(row => readFromString[EventLine](Text.raw(row.payload))).get
          assertEquals(planned.sourceUid, Some(left.uid))
          assertEquals(planned.datings.flatMap(_.sourceUid), Vector(left.uid))
          assertEquals(planned.participants.flatMap(_.sourceUid), Vector(left.uid))
          assertEquals(entries(home) -> entries(work), before)
        }
      }

    test(
      s"${twin.label}: real source contributions enumerate body-conditional anchors and plan drops or unanchored retention"
    ):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(43L), "m8_catalogue_body_choices") { home =>
        fixture(Twin.Memory, site(47L)) { work =>
          val localKey = Citekey("home2000_body")
          val incomingKey = Citekey("work2000_body")
          val _ = accepted(
            home.sources.put(
              localKey,
              source(Body.Text("A tower guarded the road while merchants crossed the river. The gate opened at dawn.")),
              summon[Creator]
            )
          )
          val _ = accepted(
            work.sources.put(
              incomingKey,
              source(Body.Text("Smoke rose above the mound as soldiers left the valley. The gate opened at dawn.")),
              summon[Creator]
            )
          )
          val _ = accepted(home.places.add(place(Place.Id("home_place"))))
          val _ = accepted(work.places.add(place(Place.Id("work_place"))))
          val _ = accepted(
            home.attestations.add(
              Attestation.Add(
                Event.Citekey.lift.carried(localKey),
                Attestation.TargetType.Place,
                Attestation.TargetId("home_place"),
                quote = Some(Attestation.Quote("A tower guarded the road"))
              )
            )
          )
          val _ = accepted(
            work.attestations.add(
              Attestation.Add(
                Event.Citekey.lift.carried(incomingKey),
                Attestation.TargetType.Place,
                Attestation.TargetId("work_place"),
                quote = Some(Attestation.Quote("Smoke rose"))
              )
            )
          )
          val common = Attestation.Quote("The gate opened at dawn")
          val _ = accepted(
            work.attestations.add(
              Attestation.Add(
                Event.Citekey.lift.carried(incomingKey),
                Attestation.TargetType.Place,
                Attestation.TargetId("work_place"),
                quote = Some(common)
              )
            )
          )
          val before = entries(home) -> entries(work)
          val service = planner(home)
          val asked = request(work)
          val open = accepted(service.plan(asked)(using readGrant))
          assertEquals(open.problems, Vector.empty)
          val body = open.issues.issues.find(_.issue.kind == PlanQuestions.Kind.BodyDiffers).get.issue
          val anchors = open.issues.issues.filter(_.issue.kind == PlanQuestions.Kind.AttestationUnanchored)
          assertEquals(open.wanted.sketches.size, 2)
          assertEquals(open.wanted.bodies, open.wanted.sketches)
          assertEquals(anchors.size, 2)
          assertEquals(anchors.flatMap(_.issue.condition.map(_.issue)).toSet, Set(body.id))
          assertEquals(
            anchors.flatMap(_.issue.condition.map(_.when)).toSet,
            Set(PlanQuestions.Alternative.KeepLeft, PlanQuestions.Alternative.KeepRight)
          )
          val incoming = anchors.find(_.issue.condition.exists(_.when == PlanQuestions.Alternative.KeepLeft)).get.issue
          val local = anchors.find(_.issue.condition.exists(_.when == PlanQuestions.Alternative.KeepRight)).get.issue
          assertEquals(open.merge.effects.tally.count(_ == PlanMerge.Count.AttestationsReanchored), 1)
          val reanchored = open.lines
            .filter(_.kind == Kind.Attestation)
            .map(row => readFromString[AttestationLine](Text.raw(row.payload)))
          assertEquals(reanchored.map(_.quote), Vector(Some(common)))
          assert(reanchored.head.charStart.nonEmpty)
          assertEquals(open.merge.effects.tombstones.map(_.uid), incoming.right.map(_.uid).toVector)
          def answered(
              keep: PlanQuestions.Alternative,
              anchor: PlanQuestions.Issue,
              choice: PlanQuestions.Alternative
          ): MergePlanner.Result = accepted(
            service.plan(
              asked
                .modify(_.answers)
                .setTo(
                  Vector(
                    PlanQuestions.Answer(body.id, PlanQuestions.Choice(keep, None), None),
                    PlanQuestions.Answer(anchor.id, PlanQuestions.Choice(choice, None), None)
                  )
                )
            )(using readGrant)
          )
          val keepRight = answered(
            keep = PlanQuestions.Alternative.KeepRight,
            local,
            choice = PlanQuestions.Alternative.KeepUnanchored
          )
          assertEquals(keepRight.issues.errors, Vector.empty)
          assert(!keepRight.issues.issues.exists(_.issue.id == incoming.id))
          assertEquals(keepRight.merge.effects.anchors.map(_.uid), local.left.map(_.uid).toVector)
          assert(
            keepRight.merge.effects.anchors.forall(value =>
              value.anchor.isEmpty && value.chunk.isEmpty && value.action == PlanMerge.AnchorAction.Keep
            )
          )
          assertEquals(keepRight.merge.effects.tombstones, Vector.empty)
          val retained =
            answered(
              keep = PlanQuestions.Alternative.KeepLeft,
              incoming,
              choice = PlanQuestions.Alternative.KeepUnanchored
            )
          assertEquals(retained.issues.errors, Vector.empty)
          assertEquals(retained.lines.count(_.kind == Kind.Attestation), 2)
          assertEquals(retained.merge.effects.tombstones, Vector.empty)
          val dropped =
            answered(keep = PlanQuestions.Alternative.KeepLeft, incoming, choice = PlanQuestions.Alternative.Drop)
          assertEquals(dropped.lines.count(_.kind == Kind.Attestation), 1)
          assertEquals(dropped.merge.effects.tombstones.map(_.uid), incoming.right.map(_.uid).toVector)
          assertEquals(accepted(service.plan(asked)(using readGrant)).hash, open.hash)
          assertEquals(entries(home) -> entries(work), before)
        }
      }

    test(s"${twin.label}: native planning localizes parent folds before matching dependent events without writes"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(11L), "m8_catalogue_planning") { home =>
        fixture(Twin.Memory, site(29L)) { work =>
          val _ = accepted(home.places.add(place(Place.Id("home_place"))))
          val _ = accepted(work.places.add(place(Place.Id("work_place"))))
          val _ = accepted(
            home.periods
              .write(Vector(period(HistoricalPeriod.Id("home_age"), HistoricalPeriod.Label("The age"))), Dataset.Local)
          )
          val parent = period(HistoricalPeriod.Id("work_age"), HistoricalPeriod.Label("The age"))
          val child = period(HistoricalPeriod.Id("child"), HistoricalPeriod.Label("Later age"))
            .modify(_.parentId)
            .setTo(Some(parent.id))
          val _ = accepted(work.periods.write(Vector(parent, child), Dataset.Local))
          val _ = accepted(home.events.put(Event.Id("home_siege"), event(Some(Place.Id("home_place")))))
          val _ = accepted(work.events.put(Event.Id("work_siege"), event(Some(Place.Id("work_place")))))
          val before = entries(home) -> entries(work)
          val service = planner(home)
          val asked = request(work)
          val result = accepted(service.plan(asked)(using readGrant))
          assertEquals(result.problems, Vector.empty)
          assertEquals(result.issues.issues, Vector.empty)
          assertEquals(result.merge.folds.size, 3)
          val planned =
            result.lines.filter(_.kind == Kind.Event).map(row => readFromString[EventLine](Text.raw(row.payload)))
          assertEquals(planned.map(_.id), Vector(Event.Id("home_siege")))
          assertEquals(planned.flatMap(_.placeId), Vector(Place.Id("home_place")))
          val periods =
            result.lines.filter(_.kind == Kind.Period).map(row => readFromString[PeriodLine](Text.raw(row.payload)))
          assertEquals(periods.find(_.id == child.id).flatMap(_.parentId), Some(HistoricalPeriod.Id("home_age")))
          val shuffled = Random(7L)
          (0 until 30).foreach { _ =>
            val permutation = asked.modify(_.entries).setTo(shuffled.shuffle(asked.entries))
            val again = accepted(service.plan(permutation)(using readGrant))
            assertEquals(again.hash, result.hash)
            assertEquals(again.merge.folds, result.merge.folds)
          }
          assertEquals(entries(home) -> entries(work), before)
        }
      }

    test(s"${twin.label}: place and period choices retain incoming previews or take incoming fields"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(13L), "m8_catalogue_choices") { home =>
        fixture(Twin.Memory, site(31L)) { work =>
          val _ = accepted(home.places.add(place(Place.Id("both"))))
          val _ = accepted(
            work.places.add(
              place(Place.Id("both")).modify(_.point).setTo(Place.Point(lat = Place.Lat(41d), lon = Place.Lon(35d)))
            )
          )
          val _ = accepted(
            home.periods
              .write(Vector(period(HistoricalPeriod.Id("age"), HistoricalPeriod.Label("Our age"))), Dataset.Local)
          )
          val _ = accepted(
            work.periods
              .write(Vector(period(HistoricalPeriod.Id("age"), HistoricalPeriod.Label("Their age"))), Dataset.Local)
          )
          val before = entries(home) -> entries(work)
          val service = planner(home)
          val asked = request(work)
          val open = accepted(service.plan(asked)(using readGrant))
          assertEquals(
            open.issues.issues.map(_.issue.kind).toSet,
            Set(PlanQuestions.Kind.PlaceDiffers, PlanQuestions.Kind.NamedPeriodDiffers)
          )
          assert(open.issues.issues.forall(_.issue.detail.exists(_.place.nonEmpty)))
          Vector(PlanQuestions.Alternative.KeepLeft, PlanQuestions.Alternative.KeepRight).foreach { alternative =>
            val answered = asked
              .modify(_.answers)
              .setTo(
                open.issues.issues
                  .map(issue => PlanQuestions.Answer(issue.issue.id, PlanQuestions.Choice(alternative, None), None))
              )
            val result = accepted(service.plan(answered)(using readGrant))
            assertEquals(result.merge.folds.size, 2)
            val incoming =
              result.lines.find(_.kind == Kind.Period).map(row => readFromString[PeriodLine](Text.raw(row.payload))).get
            assertEquals(incoming.label, HistoricalPeriod.Label("Their age"))
            val incomingPlace =
              result.lines.find(_.kind == Kind.Place).map(row => readFromString[PlaceLine](Text.raw(row.payload))).get
            assertEquals(
              incomingPlace.geom,
              open.lines
                .find(_.kind == Kind.Place)
                .map(row => readFromString[PlaceLine](Text.raw(row.payload)))
                .get
                .geom
            )
          }
          assertEquals(entries(home) -> entries(work), before)
        }
      }

    test(s"${twin.label}: event collisions validate names and keep both under a fresh incoming id"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(17L), "m8_catalogue_event_choices") { home =>
        fixture(Twin.Memory, site(37L)) { work =>
          val _ = accepted(home.events.put(Event.Id("both"), event(None)))
          val _ = accepted(
            work.events.put(Event.Id("both"), event(None).modify(_.timeSpan.notBefore).setTo(Some(Year(-1400L))))
          )
          val before = entries(home) -> entries(work)
          val service = planner(home)
          val asked = request(work)
          val open = accepted(service.plan(asked)(using readGrant))
          val issue = open.issues.issues.head.issue
          assertEquals(issue.kind, PlanQuestions.Kind.LabelTaken)
          def answered(name: PlanQuestions.Text): MergePlanner.Result = accepted(
            service.plan(
              asked
                .modify(_.answers)
                .setTo(
                  Vector(
                    PlanQuestions.Answer(issue.id, accepted(PlanQuestions.Choice.read(name)), None)
                  )
                )
            )(using readGrant)
          )
          assert(answered(PlanQuestions.Text("rename-right:Invalid Name")).issues.errors.nonEmpty)
          assert(answered(PlanQuestions.Text("rename-right:both")).issues.errors.nonEmpty)
          val result = answered(PlanQuestions.Text("rename-right:another"))
          assertEquals(result.issues.errors, Vector.empty)
          assertEquals(result.merge.folds, Vector.empty)
          assertEquals(result.merge.effects.touch, Set.empty)
          val planned =
            result.lines.find(_.kind == Kind.Event).map(row => readFromString[EventLine](Text.raw(row.payload))).get
          assertEquals(planned.id, Event.Id("another"))
          assertEquals(entries(home) -> entries(work), before)
        }
      }

    test(s"${twin.label}: planning sees staged owner writes and leaves rollback to the ambient transaction"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, site(19L), "m8_catalogue_planning_rollback") { home =>
        fixture(Twin.Memory, site(41L)) { work =>
          val original = period(HistoricalPeriod.Id("age"), HistoricalPeriod.Label("The age"))
          val _ = accepted(home.periods.write(Vector(original), Dataset.Local))
          val _ = accepted(work.periods.write(Vector(original), Dataset.Local))
          val service = planner(home)
          val asked = request(work)
          val before = entries(home)
          assertEquals(accepted(service.plan(asked)(using readGrant)).issues.issues, Vector.empty)
          val refusal: Either[Problems, Unit] = Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
          val aborted = home.transaction.atomically {
            for
              _ <- home.periods.write(
                Vector(original.modify(_.label).setTo(HistoricalPeriod.Label("Staged age"))),
                Dataset.Local
              )
              result <- service.plan(asked)(using readGrant)
              _ = assertEquals(result.issues.issues.map(_.issue.kind), Vector(PlanQuestions.Kind.NamedPeriodDiffers))
              _ <- refusal
            yield ()
          }
          assert(aborted.isLeft)
          assertEquals(entries(home), before)
          assertEquals(accepted(service.plan(asked)(using readGrant)).issues.issues, Vector.empty)
        }
      }
  }

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def bytes(value: Body.Text): Vector[Byte] = unwrap(lift.carried(value)).getBytes(UTF_8).toVector
