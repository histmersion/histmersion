package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryState}
import domain.library.citations.Edge
import domain.library.ingest.{Ingest, StoredOriginals, Upload}
import domain.library.sources.{Body, Samples, Source, SourceService}
import domain.library.stored.StoredIngest
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.{Content, Files, Location}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.Random
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class AcquiringSuite extends FunSuite:
  import AcquiringSuite.*

  private def problems[A](answer: Either[Problems, A]): Vector[Problem] =
    answer.left.toOption.toVector.flatMap(_.toVector)

  private def report(answer: Either[Problems, Acquiring.Report]): Acquiring.Report =
    answer.fold(found => fail(found.toString), identity)

  test("an open copy creates the source from its metadata, queues its OCR and assesses the new source"):
    val world = World(closedPolicy)
    val found = report(world.ingest(asked(Work.Written("10.5555/zq.open"))))
    assertEquals(found.citekey, Citekey("zqauthor2019_roads"))
    assertEquals(found.created, Acquiring.Created.New)
    assertEquals(names(found), Vector("metadata", "fetched", "references", "store", "assess"))
    assertEquals(found.edgesAdded, Acquiring.Count(1))
    assertEquals(found.dropIn, Acquiring.DropIn.Settled)
    val source = world.sources.get(found.citekey).fold(problem => fail(problem.toString), identity)
    assertEquals(source.title, Source.Title("Tin roads of Zqland"))
    assertEquals(source.provenance, Some(Source.Provenance("unpaywall")))
    assertEquals(source.status, Source.Status.Current)
    assertEquals(source.citedBy, Some(Source.Count(120)))
    assertEquals(
      world.sources.edges(found.citekey).map(_.outgoing),
      Right(Vector(Edge.Outgoing(Edge.Name.of(Samples.bare.citekey), Edge.Kind.References)))
    )
    assertEquals(found.assessment.flatMap(_.applied), Some(Source.Status.Current))
    val stored = found.steps.collect { case Acquiring.Step.Stored(_, job) => job }.flatten
    assertEquals(stored.size, 1)
    assertEquals(stored.headOption.map(job => world.jobs.find(job).map(_.kind)), Some(Right(Job.Kind("ingest"))))
    assertEquals(world.shelf.paths, Vector(Fetching.Path.LegalOnly))

  test("a converted source is not fetched again unless asked; a refetch replaces it and keeps the status"):
    val world = World(closedPolicy)
    val first = report(world.ingest(asked(Work.Written("10.5555/zq.open"))))
    val _ = world.converted(first.citekey)
    val again = report(world.ingest(asked(Work.Written("10.5555/zq.open"))))
    assertEquals(again.created, Acquiring.Created.Existing)
    assertEquals(names(again), Vector("metadata", "skipped", "references", "store", "assess"))
    assertEquals(again.file, None)
    assertEquals(again.dropIn, Acquiring.DropIn.Settled)
    assertEquals(again.assessment.flatMap(_.applied), None)
    assertEquals(world.shelf.paths.size, 1)
    val refetched =
      report(world.ingest(asked(Work.Written("10.5555/zq.open"), refetch = Acquiring.Refetch.Refetch)))
    assertEquals(
      refetched.steps.collectFirst { case Acquiring.Step.Fetched(_, replacing) => replacing },
      Some(Some(Acquiring.Original.Converted))
    )
    assertEquals(refetched.edgesAdded, Acquiring.Count(1))
    assertEquals(world.sources.edges(first.citekey).map(_.outgoing.size), Right(1))

  test("no copy leaves a metadata-only source, says what each fetcher answered and owes a drop-in"):
    val world = World(closedPolicy)
    val found = report(world.ingest(asked(Work.Written("10.5555/zq.closed"))))
    assertEquals(names(found), Vector("metadata", "missed", "chain", "references", "store", "assess"))
    assertEquals(found.dropIn, Acquiring.DropIn.Owed)
    assertEquals(found.steps.collectFirst { case Acquiring.Step.Stored(_, job) => job }, Some(None))
    assertEquals(found.steps.collectFirst { case Acquiring.Step.Missed(key) => key }, Some(Acquiring.Key.Doi(closed)))

  test("a copy's licence is recorded once, trimmed; a refetch keeps it without a step"):
    val world = World(closedPolicy)
    val first = report(world.ingest(asked(Work.Written("10.5555/zq.licensed"))))
    assertEquals(names(first), Vector("metadata", "fetched", "references", "store", "licence", "assess"))
    assertEquals(world.sources.get(first.citekey).map(_.licence), Right(Some(Source.Licence("CC BY 4.0"))))
    val again =
      report(world.ingest(asked(Work.Written("10.5555/zq.licensed"), refetch = Acquiring.Refetch.Refetch)))
    assertEquals(names(again), Vector("metadata", "fetched", "references", "store", "assess"))

  test(
    "metadata proposes the ingest name even when the identifier is a differently named holder; an explicit name wins"
  ):
    val world = World(closedPolicy)
    val held = report(world.ingest(asked(Work.Written("zqnone2000_x"))))
    assertEquals(held.citekey, Citekey("zqmaker1995_copper"))
    assertEquals(held.created, Acquiring.Created.New)
    val named = report(world.ingest(asked(Work.Written("10.5555/zq.ref1"), citekey = Some(Citekey("zqa_named")))))
    assertEquals(named.citekey, Citekey("zqa_named"))
    assertEquals(named.created, Acquiring.Created.New)

  test("a DOI no upstream knows is refused without a citekey and stored by hand with one"):
    val world = World(closedPolicy)
    assertEquals(
      problems(world.ingest(asked(Work.Written("10.5555/zq.unknown")))),
      Vector[Problem](Acquiring.Problem.NoRecord(Work.Written("10.5555/zq.unknown")))
    )
    val byHand =
      report(world.ingest(asked(Work.Written("10.5555/zq.unknown"), citekey = Some(Citekey("zqa_byhand")))))
    assertEquals(byHand.steps.headOption.map(_.ok), Some(Acquiring.Step.Ok.Failed))
    assertEquals(world.sources.get(Citekey("zqa_byhand")).map(_.title), Right(Source.Title("zqa_byhand")))

  test("an agent asks the legal chain; asking more is refused even when unauthorised fetchers are allowed"):
    val world = World(closedPolicy)
    val more =
      asked(Work.Written("10.5555/zq.closed"), chain = Acquiring.Chain.Everything, caller = Acquiring.Caller.Agent)
    assertEquals(problems(world.ingest(more)), Vector[Problem](Acquiring.Problem.LegalOnly))
    assertEquals(world.shelf.paths, Vector.empty)
    val allowed =
      World(Acquiring.Policy(unauthorised = Acquiring.Allowance.Allowed))
    assertEquals(problems(allowed.ingest(more)), Vector[Problem](Acquiring.Problem.LegalOnly))
    assertEquals(allowed.shelf.paths, Vector.empty)

  test("a person's legal-only ingest says so when unauthorised fetchers are allowed, and not otherwise"):
    val lax =
      World(Acquiring.Policy(unauthorised = Acquiring.Allowance.Allowed))
    val legal = report(lax.ingest(asked(Work.Written("10.5555/zq.closed"))))
    assertEquals(names(legal).take(2), Vector("metadata", "legal-only"))
    val everything =
      report(lax.ingest(asked(Work.Written("10.5555/zq.closed"), chain = Acquiring.Chain.Everything)))
    assertEquals(names(everything).take(2), Vector("metadata", "missed"))
    assertEquals(lax.shelf.paths, Vector(Fetching.Path.LegalOnly, Fetching.Path.AnyAllowed))

  test("an open work without a copy queues one browser download with its attempt and reuses an existing item"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val world = World(closedPolicy)
    val first = report(world.ingest(asked(Work.Written("10.5555/zq.gold"))))
    assertEquals(
      first.steps.collect { case Acquiring.Step.Acquire(offered) => offered },
      Vector(BrowserAcquiring.Offered.Added(Worklist.Id(1)))
    )
    val second = report(world.ingest(asked(Work.Written("10.5555/zq.gold"))))
    assertEquals(
      second.steps.collect { case Acquiring.Step.Acquire(offered) => offered },
      Vector(BrowserAcquiring.Offered.Existing(Worklist.Id(1)))
    )
    assertEquals(world.worklist.list(Worklist.Scope.Open).map(_.size), Right(1))
    val recorded: Map[Worklist.Id, Vector[Attempt]] =
      world.attempts.of(Vector(Worklist.Id(1))).fold(problem => fail(problem.toString), identity)
    val attempts = recorded.get(Worklist.Id(1)).toVector.flatten
    assertEquals(attempts.map(_.outcome), Vector(Attempt.Outcome.NoCopy))
    assertEquals(attempts.map(_.generation), Vector(Attempt.Generation("fixture")))
    assertEquals(attempts.flatMap(_.answers.map(_.said)), Vector(Attempt.Said.NotHeld))

object AcquiringSuite:
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)
  private def open: Work.Doi = Work.Doi("10.5555/zq.open")
  private def closed: Work.Doi = Work.Doi("10.5555/zq.closed")
  private def licensed: Work.Doi = Work.Doi("10.5555/zq.licensed")
  private def cited: Work.Doi = Work.Doi("10.5555/zq.ref1")

  private def closedPolicy: Acquiring.Policy =
    Acquiring.Policy(unauthorised = Acquiring.Allowance.Withheld)

  private def work(doi: Work.Doi, title: Work.Title, author: Work.Author, year: Year, count: Work.Count): Work =
    Work
      .empty(doi)
      .modify(_.title)
      .setTo(Some(title))
      .modify(_.authors)
      .setTo(Vector(author))
      .modify(_.year)
      .setTo(Some(year))
      .modify(_.citedBy)
      .setTo(Some(count))

  private def works: Map[Work.Doi, Work] = Map(
    Work.Doi("10.5555/zq.gold") -> work(
      Work.Doi("10.5555/zq.gold"),
      Work.Title("Gold open access on a refusing host"),
      Work.Author("Fay Zqgold"),
      Year(2022L),
      Work.Count(9)
    ).modify(_.access).setTo(Work.Access.Open),
    open -> work(open, Work.Title("Tin roads of Zqland"), Work.Author("Ann Zqauthor"), Year(2019L), Work.Count(120)),
    closed ->
      work(closed, Work.Title("A closed study of Zqtell"), Work.Author("Di Zqreader"), Year(2021L), Work.Count(5)),
    licensed ->
      work(licensed, Work.Title("A licensed Zq survey"), Work.Author("Qi Zqlicence"), Year(2020L), Work.Count(7)),
    cited -> work(cited, Work.Title("Copper of Zqisles"), Work.Author("Cy Zqmaker"), Year(1995L), Work.Count(3))
  )

  private def asked(
      id: Work.Written,
      citekey: Option[Citekey] = None,
      refetch: Acquiring.Refetch = Acquiring.Refetch.Reuse,
      chain: Acquiring.Chain = Acquiring.Chain.LegalOnly,
      caller: Acquiring.Caller = Acquiring.Caller.Person
  ): Acquiring.Asked =
    Acquiring.Asked(id, citekey, None, refetch, chain, caller)

  private def names(report: Acquiring.Report): Vector[String] = report.steps.map {
    case Acquiring.Step.Metadata(_, _, _) => "metadata"
    case Acquiring.Step.LegalOnly         => "legal-only"
    case Acquiring.Step.Fetched(_, _)     => "fetched"
    case Acquiring.Step.Skipped(_, _)     => "skipped"
    case Acquiring.Step.Missed(_)         => "missed"
    case Acquiring.Step.Answered(_)       => "chain"
    case Acquiring.Step.References(_, _)  => "references"
    case Acquiring.Step.Stored(_, _)      => "store"
    case Acquiring.Step.Licensed(_)       => "licence"
    case Acquiring.Step.Acquire(_)        => "acquire"
    case Acquiring.Step.Assessed(_, _)    => "assess"
  }

  private def copy(source: Fetching.Source, text: String, licence: Option[Work.Licence]): Fetching.Copy =
    Fetching.Copy(
      source,
      Some(Work.Url("https://shelf.zq.example/copy.pdf")),
      Upload.Bytes.copied(Content.utf8(text).toBytes),
      Upload.Extension("pdf"),
      licence
    )

  final private class Fixed extends Scholarly:
    private def none: Problems = NonEmptyVector.one(Identifier.Problem.Blank)
    def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] = Right(Vector.empty)
    def work(doi: Work.Doi): Either[Problems, Work] = works.get(doi).toRight(none)
    def references(doi: Work.Doi): Either[Problems, Deposited.Listed] =
      Right(
        Deposited.Listed(
          Deposited.Backend.Crossref,
          if doi == open then Vector(Deposited(None, Vector.empty, None, Some(cited), None)) else Vector.empty
        )
      )
    def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]] = Right(Vector.empty)
    def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] =
      Left(none)
    def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] = Left(none)
    def retractions(): Either[Problems, Retraction.Csv] = Left(none)

  final private class Shelf extends Fetching:
    def generation: Attempt.Generation = Attempt.Generation("fixture")
    private val asked: AtomicReference[Vector[Fetching.Path]] = AtomicReference(Vector.empty)
    def paths: Vector[Fetching.Path] = asked.get()
    def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched =
      val _ = asked.updateAndGet(_ :+ path)
      wanted.doi match
        case Some(doi) if doi == open =>
          Fetching.Fetched.Found(copy(Fetching.Source("unpaywall"), "%PDF open", None))
        case Some(doi) if doi == licensed =>
          Fetching.Fetched.Found(copy(Fetching.Source("zq-shelf"), "%PDF licensed", Some(Work.Licence(" CC BY 4.0 "))))
        case _ =>
          Fetching.Fetched.Missing(
            Vector(
              Fetching.Answer(
                Fetching.Fetcher("unpaywall"),
                Fetching.Said.Missed(Fetching.Absence.NotHeld, Fetching.Failure.NotFound)
              )
            )
          )

  final private class World(policy: Acquiring.Policy) extends SharedCapability:
    private given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    private val site = Samples.site
    private val seeded = Samples.bare.modify(_.doi).setTo(Some(Source.Doi("10.5555/zq.ref1")))
    val sources: SourceService = SourceService.InMemory(
      SharedState(LibraryState.empty.modify(_.sources).setTo(Map(seeded.citekey -> seeded))),
      site
    )
    val jobs: JobService =
      JobService.InMemory(SharedState(Map.empty[Id[Job], Job]), site.clock, Ids(site.clock, Random(3)))
    val shelf: Shelf = Shelf()
    private val items = new Ingest.Queue.Items:
      def check(item: Ingest.Item): Either[Problems, Unit] = Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))
    private val queue = Ingest.Queue(
      sources,
      StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool)),
      jobs,
      items,
      Upload.Size(1048576L),
      details = StoredIngest
    )
    private val discovery = Discovery(
      sources,
      Fixed(),
      AssessmentService.InMemory(SharedState(AssessmentService.State.empty), sources, site.clock),
      Discovery.Settings(
        since = Year(1900L),
        searchLimit = Scholarly.Limit(25),
        followupsLimit = Scholarly.Limit(100),
        largest = Scholarly.Limit(500),
        assessment = Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))
      )
    )
    val worklist: WorklistService = WorklistService.InMemory(SharedState(WorklistService.State.empty), site.clock)
    val attempts: AttemptService = AttemptService.InMemory(SharedState(Map.empty), worklist)
    private val acquiring = Acquiring(
      sources,
      discovery,
      shelf,
      queue,
      Live.fixed(policy),
      BrowserAcquiring(worklist, attempts, shelf, site.clock)
    )

    def ingest(asked: Acquiring.Asked): Either[Problems, Acquiring.Report] = acquiring.ingest(asked, creator)

    def converted(citekey: Citekey): Either[Problems, Source] =
      sources.converted(citekey, Body.Text("# A body"), Source.Sha256("ab"), creator)
