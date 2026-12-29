package com.histmersion
package domain.research.articles

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.research.articles.review.ReviewWorld
import domain.research.articles.stored.Yaml
import util.data.diagnostics.Figure
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class ArticleServiceContract extends FunSuite:
  protected def withService[A](fixture: ResearchFixture)(use: ArticleService => A): A
  protected def withAtomicService[A](fixture: ResearchFixture)(use: (ArticleService, SharedTransactor) => A): A

  test("inventory sees ambient writes and rollback restores every count and alias on both twins"):
    withAtomicService(ResearchFixture.kept) { (service, transaction) =>
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      val before = service.inventory.getOrElse(fail("inventory"))
      val refusal: Problems = NonEmptyVector.one(Article.Problem.Missing(Slug("abort")))
      val refused: Either[Problems, ResearchInventory] = transaction.atomically {
        service.deleted(Slug("walls")).flatMap { _ =>
          val staged = service.inventory.getOrElse(fail("staged inventory"))
          assertEquals(staged.articles, Figure.Count(1L))
          assertEquals(staged.aliases, Vector.empty)
          Left(refusal)
        }
      }
      assertEquals(refused, Left(refusal))
      assertEquals(service.inventory, Right(before))
      val committed = transaction
        .atomically {
          service.deleted(Slug("walls")).flatMap(_ => service.inventory)
        }
        .getOrElse(fail("commit"))
      assertEquals(committed.articles, Figure.Count(1L))
      assertEquals(committed.aliases, Vector.empty)
      assertEquals(service.inventory, Right(committed))
    }

  test("the data contribution counts every owned table and orders aliases independently of database collation"):
    val state = ResearchFixture.kept.state
      .modify(_.aliases)
      .setTo(
        Map(
          Slug("z-old") -> Slug("walls"),
          Slug("a_old") -> Slug("index"),
          Slug("a-old") -> Slug("walls"),
          Slug("a.old") -> Slug("walls")
        )
      )
    withService(ResearchFixture(state)) { service =>
      val inventory = service.inventory.getOrElse(fail("inventory"))
      assertEquals(inventory, ResearchInventory.of(state))
      assertEquals(inventory.aliases.map(_.former), Vector(Slug("a-old"), Slug("a.old"), Slug("a_old"), Slug("z-old")))
      assertEquals(
        inventory.tables.map(_._2),
        Vector(
          Figure.Count(2L),
          Figure.Count(4L),
          Figure.Count(3L),
          Figure.Count(5L),
          Figure.Count(0L),
          Figure.Count(0L)
        )
      )
      assertEquals(
        inventory.figures,
        Vector(
          Figure(
            Figure.Noun("articles"),
            Figure.Count(2L)
          )
        )
      )
      assertEquals(service.inventory, Right(inventory))
    }

  test("an empty research contribution retains all six zero table counts and the article figure"):
    withService(ResearchFixture(ResearchState.empty)) { service =>
      val inventory = service.inventory.getOrElse(fail("inventory"))
      assertEquals(inventory, ResearchInventory.of(ResearchState.empty))
      assertEquals(inventory.tables.size, 6)
      assertEquals(inventory.figures.size, 1)
    }

  test("retained versions and populated review ledgers contribute counts and deletion removes both"):
    val state = ResearchFixture.kept.state
      .modify(_.ledgers)
      .setTo(
        Map(
          Slug("walls") -> ReviewWorld.history.modify(_.slug).setTo(Slug("walls"))
        )
      )
    withService(ResearchFixture(state)) { service =>
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      val rewrite = Article.Rewrite(
        Slug("walls"),
        Article.Body("The replacement."),
        None,
        Set.empty,
        expected = ResearchFixture.article.updated,
        at = Article.Time.of(WritingServiceContract.putAt)
      )
      assert(service.rewritten(rewrite, Creator.Manual(Creator.Part.Unrecorded)).isRight)
      val replaced = service.inventory.getOrElse(fail("inventory"))
      assertEquals(replaced.versions, Figure.Count(1L))
      assertEquals(replaced.ledgers, Figure.Count(1L))
      assert(service.deleted(Slug("walls")).isRight)
      val deleted = service.inventory.getOrElse(fail("inventory"))
      assertEquals(deleted.versions, Figure.Count(0L))
      assertEquals(deleted.ledgers, Figure.Count(0L))
    }

  test("load retains every field, comma-bearing arrays, provenance and inclusive period bounds"):
    withService(ResearchFixture.kept) { service =>
      assertEquals(service.load(Slug("walls")), Right(Some(ResearchFixture.article)))
      assertEquals(service.load(Slug("absent")), Right(None))
      assertEquals(ResearchFixture.article.period, Period.from(Year(-1200), Year(-1100)).toOption)
    }

  test("canonical follows aliases while load and refs name only stored slugs"):
    withService(ResearchFixture.kept) { service =>
      assertEquals(service.canonical(Slug("former-walls")), Right(Slug("walls")))
      assertEquals(service.canonical(Slug("absent")), Right(Slug("absent")))
      assertEquals(service.load(Slug("former-walls")), Right(None))
      assertEquals(service.slugs, Right(Vector(Slug("index"), Slug("walls"))))
      assertEquals(
        service.refs(Set(Slug("walls"), Slug("index"), Slug("absent"), Slug("former-walls"))),
        Right(ResearchFixture.kept.articles.map(a => Article.Ref(a.slug, a.title, a.summary)))
      )
      assertEquals(service.refs(Set.empty), Right(Vector.empty))
    }

  test("a former slug supplies the same canonical article note on both twins"):
    withService(ResearchFixture.kept) { service =>
      def note(slug: Slug) = for
        current <- service.canonical(slug)
        loaded <- service.load(current)
      yield loaded.map(article => Yaml().written(Article.Note(article, None)))
      assertEquals(note(Slug("former-walls")), note(Slug("walls")))
      assertEquals(note(Slug("walls")), Right(Some(Yaml().written(Article.Note(ResearchFixture.article, None)))))
      assertEquals(note(Slug("absent")), Right(None))
    }

  test("source backlinks have a title order and article backlinks omit self links"):
    withService(ResearchFixture.kept) { service =>
      assertEquals(
        service.backlinks(Article.Target("alpha1990_walls"), Article.Link.Kind.Source),
        Right(
          Vector(
            Article.Backlink(Slug("index"), Article.Title("An index")),
            Article.Backlink(Slug("walls"), Article.Title("The walls"))
          )
        )
      )
      assertEquals(
        service.backlinks(Article.Target("walls"), Article.Link.Kind.Article),
        Right(Vector(Article.Backlink(Slug("index"), Article.Title("An index"))))
      )
      assertEquals(service.backlinks(Article.Target("unknown"), Article.Link.Kind.Source), Right(Vector.empty))
    }

  test("an event's citing articles are its sources' source backlinks, one per article, by slug"):
    withService(ResearchFixture.kept) { service =>
      val walls = Event.Citekey("alpha1990_walls")
      assertEquals(
        EventCitations(service).citing(Vector(walls, Event.Citekey("zqunknown2020_none"), walls)),
        Right(
          Vector(
            Event.ArticleRef(Event.ArticleRef.Slug("index"), Event.ArticleRef.Title("An index"), walls),
            Event.ArticleRef(Event.ArticleRef.Slug("walls"), Event.ArticleRef.Title("The walls"), walls)
          )
        )
      )
      assertEquals(EventCitations(service).citing(Vector.empty), Right(Vector.empty))
    }

  test("source backlinks follow the twin's title order where collations differ: case, accents, punctuation, non-BMP"):
    withService(ResearchFixture.titled) { service =>
      assertEquals(
        service.backlinks(Article.Target("alpha1990_walls"), Article.Link.Kind.Source).map(_.map(_.slug)),
        Right(
          Vector(
            Slug("t-upper"),
            Slug("t-dash"),
            Slug("t-tie1"),
            Slug("t-tie2"),
            Slug("t-lower"),
            Slug("t-plain"),
            Slug("t-accent"),
            Slug("t-wide"),
            Slug("t-emoji")
          )
        )
      )
    }

  test("cites lists only an article's source targets, dangling ones included, in the twin's order"):
    withService(ResearchFixture.kept) { service =>
      assertEquals(
        service.cites(Slug("index")),
        Right(Vector(Article.Target("alpha1990_walls"), Article.Target("dangling2000_source")))
      )
      assertEquals(service.cites(Slug("walls")), Right(Vector(Article.Target("alpha1990_walls"))))
      assertEquals(service.cites(Slug("former-walls")), Right(Vector.empty))
      assertEquals(service.cites(Slug("absent")), Right(Vector.empty))
    }

  test("critique reasons are an article's own, by critic then criticised, with who set them"):
    withService(ResearchFixture.kept) { service =>
      assertEquals(service.critiques(Slug("walls")), Right(Vector(ResearchFixture.gated, ResearchFixture.walled)))
      assertEquals(service.critiques(Slug("index")), Right(Vector(ResearchFixture.indexed)))
      assertEquals(service.critiques(Slug("former-walls")), Right(Vector.empty))
    }

  test("known resolves current names and stable UIDs in a batch"):
    withService(ResearchFixture.kept) { service =>
      assertEquals(
        service.known(Set(Slug("former-walls"), Slug("absent")), Set.empty),
        Right(
          Article.Known(
            Vector(Article.Identity(ResearchFixture.article.slug, ResearchFixture.uid, ResearchFixture.article.title)),
            Map(Slug("former-walls") -> Slug("walls"))
          )
        )
      )
      assertEquals(
        service.known(Set.empty, Set(ResearchFixture.uid)),
        Right(
          Article.Known(
            Vector(Article.Identity(ResearchFixture.article.slug, ResearchFixture.uid, ResearchFixture.article.title)),
            Map.empty
          )
        )
      )
      assertEquals(service.known(Set.empty, Set.empty), Right(Article.Known(Vector.empty, Map.empty)))
    }

  test("unread excludes keys and UIDs before paging with an exact total and inclusive period"):
    withService(ResearchFixture.kept) { service =>
      val empty = Article.Read(Set.empty, Set.empty)
      val page = Paging(Paging.Size(1), Paging.Offset(1))
      val wall =
        Article.Entry(Slug("walls"), ResearchFixture.uid, Article.Title("The walls"), ResearchFixture.article.period)
      assertEquals(service.unread(empty, page), Right(Paging.Paged(Vector(wall), Paging.Total(2))))
      assertEquals(
        service.unread(Article.Read(Set(Slug("walls")), Set.empty), page),
        Right(Paging.Paged(Vector.empty, Paging.Total(1)))
      )
      assertEquals(
        service.unread(Article.Read(Set(Slug("index")), Set(ResearchFixture.uid)), Paging.first(Paging.Size(10))),
        Right(Paging.Paged(Vector.empty, Paging.Total(0)))
      )
    }
