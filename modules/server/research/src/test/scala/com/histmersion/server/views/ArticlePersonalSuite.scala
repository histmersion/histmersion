package com.histmersion
package server.views

import domain.automation.goals.GoalReferable
import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.library.LibraryState
import domain.library.sources.Source
import domain.media.assets.IdentityService
import domain.personal.{
  Bookmark,
  BookmarkService,
  Listed,
  Note,
  NoteService,
  Personal,
  ReadingService,
  ReadMark,
  Target
}
import domain.research.articles.{Article, ArticleService, ResearchState, Slug, WritingService}
import kernel.Words
import server.{PersonalOwners, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.identity.{Ids, Origin, Readable, Readables, Record, RecordService, Referable, Referables, Reference}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class ArticlePersonalSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)
  private def uid: Id[Record] = Id.v7[Record](clock.instant(), Id.Random(high = 2L, low = 1L))
  private def origin: Id[Origin] = Id.v7[Origin](clock.instant(), Id.Random(high = 2L, low = 2L))
  private def article: Article = Article(
    slug = Slug("walls"),
    uid = uid,
    title = Article.Title("The walls"),
    kind = Article.Kind.Concept,
    body = Article.Body("A reading."),
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    period = None,
    filter = None,
    reasons = Map.empty,
    creator = Creator.unrecorded,
    origin = origin,
    created = None,
    updated = Article.Time.of(clock)
  )

  private def state: ResearchState =
    ResearchState.empty.modify(_.articles).setTo(Map(article.slug -> article))
  private def item: Target.Item = Target.Item(Reference.Kind.Article, Target.Key("walls"), None)

  private def referable(articles: ArticleService): Referable =
    Referable.Recorded(ArticleReferable(articles), RecordService.InMemory(SharedState(Record.Fates.none)))

  test("article titles and stable UIDs flow through bookmark and note services"):
    val kept = SharedState(state)
    val articles = ArticleService.InMemory(kept)
    val contribution = referable(articles)
    val referables = Referables.of(Vector(contribution)).getOrElse(fail("article contribution"))
    val bookmarks = BookmarkService.InMemory(
      SharedState(Map.empty[Id[Bookmark], Bookmark]),
      BookmarkService.Site(clock, Ids(clock, Random(17)), origin, referables)
    )
    val notes = NoteService.InMemory(
      SharedState(Map.empty[Id[Note], Note]),
      NoteService.Site(clock, Ids(clock, Random(29)), origin, referables)
    )
    val added = bookmarks
      .add(Personal.Owner.Local, BookmarkService.Added(item, None, None), Creator.unrecorded)
      .getOrElse(fail("bookmark article"))
    val note = notes
      .add(Personal.Owner.Local, NoteService.Added(item, Note.Body("A note"), None), Creator.unrecorded)
      .getOrElse(fail("note article"))
    assertEquals(Target.item(added.target).flatMap(_.uid), Some(uid))
    assertEquals(Target.item(note.target).flatMap(_.uid), Some(uid))
    val moved = article.modify(_.slug).setTo(Slug("stone-walls")).modify(_.title).setTo(Article.Title("Stone walls"))
    kept.set(
      ResearchState.empty
        .modify(_.articles)
        .setTo(Map(moved.slug -> moved))
        .modify(_.aliases)
        .setTo(Map(Slug("walls") -> moved.slug))
    )
    val described = contribution
      .describe(Set(Reference(Reference.Kind.Article, item.key, Some(uid))))
      .getOrElse(fail("describe article"))
    assertEquals(
      described.values.toVector,
      Vector(
        Referable.Described(
          Target.Key("stone-walls"),
          Some(Target.Label("Stone walls")),
          Referable.State.Renamed(Target.Key("stone-walls"))
        )
      )
    )
    val shown = Listed.Shown(
      Target.Item(Reference.Kind.Article, Target.Key("stone-walls"), Some(uid)),
      Some(Target.Label("Stone walls")),
      Referable.State.Renamed(Target.Key("stone-walls"))
    )
    assertEquals(
      bookmarks
        .list(Personal.Owner.Local, BookmarkService.Asked(None, Words.everything, Paging.Size(10)))
        .map(_.map(_.shown)),
      Right(Vector(shown))
    )
    assertEquals(notes.find(Personal.Owner.Local, note.id).map(_.shown), Right(shown))
    val resolved = Reference(Reference.Kind.Article, item.key, Some(uid))
    assertEquals(contribution.resolve(Reference.Kind.Article, item.key), Right(Some(resolved)))

  test("article unread uses its service, excludes read UIDs after rename and ignores another kind's keys"):
    val kept = SharedState(state)
    val articles = ArticleService.InMemory(kept)
    val references = Referables.of(Vector(referable(articles))).getOrElse(fail("article referable"))
    val contribution = ArticleReadable(articles)
    val readables = Readables.of(Vector(contribution)).getOrElse(fail("article readable"))
    val reading = ReadingService.InMemory(
      SharedState(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
      ReadingService.Site(clock, Ids(clock, Random(31)), origin, references, readables)
    )
    val page = Paging.first(Paging.Size(10))
    val before = reading.unread(Personal.Owner.Local, Reference.Kind.Article, page).getOrElse(fail("unread articles"))
    assertEquals(before.items.map(_.title), Vector(Target.Label("The walls")))
    val _ = reading
      .mark(Personal.Owner.Local, ReadingService.Marked(item, ReadMark.Change.Read, None))
      .getOrElse(fail("mark article"))
    val moved = article.modify(_.slug).setTo(Slug("stone-walls"))
    kept.set(
      ResearchState.empty
        .modify(_.articles)
        .setTo(Map(moved.slug -> moved))
        .modify(_.aliases)
        .setTo(Map(Slug("walls") -> moved.slug))
    )
    assertEquals(
      reading.unread(Personal.Owner.Local, Reference.Kind.Article, page),
      Right(Paging.Paged(Vector.empty[Readable.Unread], Paging.Total(0)))
    )
    assertEquals(
      contribution
        .unread(Reference.Kind.Article, Set(Reference(Reference.Kind.Source, Target.Key("stone-walls"), None)), page)
        .map(_.total),
      Right(Paging.Total(1))
    )

  test("a renamed and a deleted article leave no bookmark dangling in the in-memory twins (G102)"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    val other = article
      .modify(_.slug)
      .setTo(Slug("gate"))
      .modify(_.uid)
      .setTo(Id.v7[Record](clock.instant(), Id.Random(high = 2L, low = 3L)))
    val kept = SharedState(state.modify(_.articles).setTo(Map(article.slug -> article, other.slug -> other)))
    val articles = ArticleService.InMemory(kept)
    val fates = SharedState(Record.Fates.none)
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector.empty,
        TestResearchDefaults.owner,
        articles = articles
      )
      .composition
    val owners = PersonalOwners
      .of(
        Vector(
          PersonalOwners.Targets.owned(Vector(GoalReferable(composition.goals)), Vector.empty),
          PersonalOwners.Targets
            .owned(Vector(Event.Referable(composition.events, TestResearchDefaults.eventReading)), Vector.empty),
          PersonalOwners.Targets.referable(
            PictureReferable(IdentityService.InMemory(SharedState(LibraryState.empty), Source.Media()))
          ),
          PersonalOwners.Targets
            .owned(Vector(Source.Referable(composition.sources)), Vector(Source.Readable(composition.sources))),
          PersonalOwners.Targets.owned(Vector(ArticleReferable(articles)), Vector(ArticleReadable(articles)))
        ),
        RecordService.InMemory(fates)
      )
      .getOrElse(fail("owners"))
    val writing = WritingService.InMemory(
      WritingService.Site(
        articles = articles,
        sources = composition.sources,
        citations = composition.citations,
        formatting = composition.articleFormatting,
        reasons = Article.Rationale.Chars(500),
        ids = Ids(clock, Random(37)),
        origin = origin,
        clock = clock
      ),
      RecordService.InMemory(fates)
    )
    val bookmarks = BookmarkService.InMemory(
      SharedState(Map.empty[Id[Bookmark], Bookmark]),
      BookmarkService.Site(clock, Ids(clock, Random(17)), origin, owners.referables)
    )
    Vector(item, Target.Item(Reference.Kind.Article, Target.Key("gate"), None)).foreach { marked =>
      bookmarks
        .add(Personal.Owner.Local, BookmarkService.Added(marked, None, None), Creator.unrecorded)
        .getOrElse(fail("bookmark article"))
    }
    assertEquals(
      writing.rename(slug = article.slug, to = Slug("stone-walls"), Creator.unrecorded).map(_.to),
      Right(Slug("stone-walls"))
    )
    assertEquals(writing.delete(Slug("gate")), Right(Slug("gate")))
    val states = bookmarks
      .list(Personal.Owner.Local, BookmarkService.Asked(None, Words.everything, Paging.Size(10)))
      .getOrElse(fail("bookmarks"))
      .flatMap(found => Target.item(found.shown.target).map(_.key -> found.shown.state))
    assertEquals(states.size, 2)
    assert(
      states.contains(Target.Key("stone-walls") -> Referable.State.Renamed(Target.Key("stone-walls"))),
      states.toString
    )
    assert(
      states.exists {
        case (key, Referable.State.Deleted(_)) => key == Target.Key("gate")
        case _                                 => false
      },
      states.toString
    )
