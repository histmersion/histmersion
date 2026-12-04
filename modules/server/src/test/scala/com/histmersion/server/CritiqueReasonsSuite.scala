package com.histmersion
package server
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.{sentence, sentences}

import com.histmersion.testsupport.ComparedByValue.given

import hearth.kindlings.optics.syntax.*

import com.histmersion.domain.research.articles.ArticleFixtures

import com.augustnagro.magnum.*
import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.util.database.{Db, Migrate}
import com.histmersion.db.*
import com.histmersion.api.aliases.LabelRename
import com.histmersion.api.library.EdgesPatch
import com.histmersion.api.library.Citekey as ApiCitekey
import com.histmersion.domain.library.Citekey
import com.histmersion.api.research.CritiqueReason
import com.histmersion.domain.research.workflows.ResearchTransformers.critiqueReasonOut
import io.scalaland.chimney.dsl.*
import com.histmersion.api.library.Edge
import com.histmersion.api.library.Rename
import com.histmersion.api.library.Source
import com.histmersion.api.research.Article
import com.histmersion.db.DbSuite
import com.histmersion.db.TestDb
import com.histmersion.config.DbConfig
import com.histmersion.api.catalogue.Year
import com.histmersion.api.automation.Activity
import com.histmersion.api.research.Coverage
import com.histmersion.util.database.TestCreators.given
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.library.sources.LibraryTransformers.given

/** V091 — the critique checklist's stored reasons (docs/research-review-convergence.md §6.8) against a `*_test`
  * database: written and read through `patch_article`'s one path, refused without a disagreement edge, kept under the
  * edge's direction, removed by an empty reason, and following the article (rename, delete) and both sources (a citekey
  * rename, a delete); the checklist itself with aliases resolved. Skipped without HISTMERSION_TEST_DB_URL.
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class CritiqueReasonsSuite extends DbSuite:
  private val testDb = TestDb.url
  override def munitIgnore: Boolean = testDb.isEmpty

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private lazy val cfg =
    val b = AppConfig.load()
    b.modify(_.db).setTo(b.db.modify(_.url).setTo(DbConfig.Url(testDb.get)))
  private lazy val ds = testPool(cfg.db)
  private lazy val h = ServerWiring(Deps(cfg, ds))

  private val Slug = research.Slug("zzcrit_bough")
  private val Frazer = Citekey("zzcrit1922_golden")
  private val Smith = Citekey("zzcrit1987_dying")
  private val Brown = Citekey("zzcrit1999_rites")
  private val Lone = Citekey("zzcrit2005_lone")
  private val FrazerRef = ApiCitekey("zzcrit1922_golden")
  private val SmithRef = ApiCitekey("zzcrit1987_dying")
  private val BrownRef = ApiCitekey("zzcrit1999_rites")
  private val LoneRef = ApiCitekey("zzcrit2005_lone")

  private def clean(): Unit =
    Migrate.run(ds)
    connect(ds):
      sql"DELETE FROM article_aliases WHERE alias LIKE 'zzcrit%'".update.run()
      sql"DELETE FROM article_versions WHERE slug LIKE 'zzcrit%'".update.run()
      sql"DELETE FROM articles WHERE slug LIKE 'zzcrit%'".update.run()
      sql"DELETE FROM source_aliases WHERE alias LIKE 'zzcrit%'".update.run()
      sql"DELETE FROM sources WHERE citekey LIKE 'zzcrit%'".update.run()

  override def beforeEach(context: BeforeEach): Unit = clean()
  override def afterEach(context: AfterEach): Unit = clean()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def seed(): Unit =
    List(Frazer -> 1922, Smith -> 1987, Brown -> 1999, Lone -> 2005).foreach { (ck, y) =>
      assert(
        h.library.sources
          .put(
            ck,
            Source
              .Put(title = api.library.Title(s"Title of $ck"), year = (Some(y)).map(Year.apply))
              .transformInto[domain.library.Source.Put]
          )
          .isRight
      )
    }
    assert(
      h.library.sources
        .patch(
          Smith,
          Source
            .Patch(edges = Some(EdgesPatch(add = List(Edge.Input(FrazerRef, Edge.Kind.Refutes)))))
            .transformInto[domain.library.Source.Patch]
        )
        .isRight
    )
    assert(
      h.library.sources
        .patch(
          Brown,
          Source
            .Patch(edges =
              Some(
                EdgesPatch(add =
                  List(
                    Edge.Input(FrazerRef, Edge.Kind.Challenges),
                    Edge.Input(FrazerRef, Edge.Kind.Updates)
                  )
                )
              )
            )
            .transformInto[domain.library.Source.Patch]
        )
        .isRight
    )
    val body = Article.Body(
      s"The dying god [[$Frazer]] is a type; [[$Smith]] refutes it.\n\n## Disagreements\n\nRites differ [[$Frazer]]."
    )
    assert(
      h.research.articles
        .put(Slug, Article.Put(Article.Title("The golden bough"), Article.Kind.Wire("concept"), body))
        .isRight
    )

  private def patch(rs: CritiqueReason*) = h.research.articles.patch(Slug, Article.Patch(critiqueReasons = rs.toList))
  private def stored =
    ArticleFixtures.critiques(ds, Slug).transformInto[List[CritiqueReason]].map(r => (r.src, r.dst, r.reason, r.by))

  test("set, read, refuse, normalise the direction, remove; the article's row is not touched"):
    seed()
    assertEquals(
      h.research.articles
        .critiques(Slug, h.research.articles.get(Slug).toOption.get.article.body)
        .map(p => (p.ref.wire, p.kinds, p.state.wire)),
      List(
        (s"$Smith>$Frazer", List("refutes"), "addressed"),
        (s"$Brown>$Frazer", List("challenges", "updates"), "open")
      )
    )
    val token = h.research.articles.get(Slug).toOption.get.article.updatedAt
    // the pair named the other way round is kept under the edge's direction; an explicit setter is kept
    assert(
      patch(
        CritiqueReason(FrazerRef, BrownRef, Coverage.Rationale(" Cited for the\nrites only. "))
      ).isRight
    )
    assert(
      patch(
        CritiqueReason(
          SmithRef,
          FrazerRef,
          Coverage.Rationale("x"),
          Some(Activity.Actor("skeptic (agent run abcd1234)"))
        )
      ).isRight
    )
    assertEquals(
      stored.map((src, dst, reason, by) => (src.value: String, dst.value: String, reason, by)),
      List(
        (Smith, Frazer, Coverage.Rationale("x"), Some("skeptic (agent run abcd1234)")),
        (Brown, Frazer, Coverage.Rationale("Cited for the rites only."), Some("person"))
      )
    )
    assertEquals(h.research.articles.get(Slug).toOption.get.article.updatedAt, token)
    assertEquals(h.research.articles.versions(Slug).toOption.get, Nil, "no version for a reason alone")
    assertEquals(h.research.articles.openCritiques(Slug), Some(0))
    // refused, nothing written: no edge, an unknown citekey, a reason too long — and the whole patch with them
    assert(
      patch(CritiqueReason(LoneRef, FrazerRef, Coverage.Rationale("y"))).left
        .exists(_.problems.sentences.mkString("; ").contains("no challenges/refutes/updates/superseded_by edge"))
    )
    assert(
      patch(
        CritiqueReason(
          api.library.Citekey("zzcrit0000_ghost"),
          FrazerRef,
          Coverage.Rationale("y")
        )
      ).left.exists(_.problems.sentences.mkString("; ").contains("unknown citekey"))
    )
    assert(patch(CritiqueReason(BrownRef, FrazerRef, Coverage.Rationale("z" * 501))).isLeft)
    assert(
      h.research.articles
        .patch(
          Slug,
          Article.Patch(
            title = Some(Article.Title("Changed")),
            critiqueReasons = List(CritiqueReason(LoneRef, FrazerRef, Coverage.Rationale("y")))
          )
        )
        .isLeft
    )
    assertEquals(h.research.articles.get(Slug).toOption.get.article.title, "The golden bough")
    // a reason with a body edit: both in one transaction (the body is a new version)
    assert(
      h.research.articles
        .patch(
          Slug,
          Article.Patch(
            append = Some(Article.Patch.Append(s"More [[$Frazer]].")),
            critiqueReasons = List(CritiqueReason(SmithRef, FrazerRef, Coverage.Rationale("")))
          )
        )
        .isRight
    )
    assertEquals(stored.map(_._1.value: String), List(Brown))
    assertEquals(h.research.articles.versions(Slug).toOption.get.size, 1)

  test("the reasons follow the article (rename, delete) and both sources (citekey rename, delete)"):
    seed()
    assert(
      patch(CritiqueReason(BrownRef, FrazerRef, Coverage.Rationale("Cited for the rites only."))).isRight
    )
    // a citekey rename carries it; the old citekey still names the pair
    assert(
      h.library.sources.rename(Brown, Rename.Request(api.library.Citekey("zzcrit1999_ritesb"))).isRight
    )
    assertEquals(stored.map(_._1), List("zzcrit1999_ritesb"))
    assert(
      patch(CritiqueReason(BrownRef, FrazerRef, Coverage.Rationale("Renamed, still the same."))).isRight
    )
    assertEquals(
      stored.map(r => (r._1, r._3)),
      List(("zzcrit1999_ritesb", Coverage.Rationale("Renamed, still the same.")))
    )
    // the article's rename carries it
    assert(h.research.articles.rename(Slug, LabelRename(LabelRename.To("zzcrit_bough2"))).isRight)
    assertEquals(ArticleFixtures.critiques(ds, domain.research.Slug("zzcrit_bough2")).size, 1)
    assertEquals(h.research.articles.openCritiques(domain.research.Slug("zzcrit_bough2")), Some(0))
    // the source's delete drops it
    assert(
      h.library.sources
        .delete(Citekey("zzcrit1999_ritesb"), Source.DeleteRequest(apply = Source.DeleteRequest.Apply.Apply))
        .isRight
    )
    assertEquals(ArticleFixtures.critiques(ds, domain.research.Slug("zzcrit_bough2")), Nil)
    // and the article's delete drops the rest
    assert(
      h.research.articles
        .patch(
          domain.research.Slug("zzcrit_bough2"),
          Article
            .Patch(critiqueReasons = List(CritiqueReason(SmithRef, FrazerRef, Coverage.Rationale("x"))))
        )
        .isRight
    )
    assert(h.research.articles.delete(domain.research.Slug("zzcrit_bough2")).isRight)
    assertEquals(
      connect(ds)(
        sql"SELECT count(*)::int FROM article_critique_reasons WHERE slug LIKE 'zzcrit%'".query[Int].run().head
      ),
      0
    )

  test("the checklist resolves an old citekey and a short form in the body as the page does"):
    seed()
    assert(
      h.library.sources.rename(Smith, Rename.Request(api.library.Citekey("zzcrit1987_dyingb"))).isRight
    )
    // the body still says [[zzcrit1987_dying]] (an alias now) and the short form [[zzcrit1922]]
    val body = Article.Body(s"The type [[zzcrit1922]] and its critic [[$Smith]].\n\nRites [[$Brown]].")
    assertEquals(
      h.research.articles
        .critiques(Slug, body)
        .map(p => (p.ref.wire, p.state.wire, p.src.cited.cited, p.dst.cited.cited)),
      List((s"zzcrit1987_dyingb>$Frazer", "addressed", true, true), (s"$Brown>$Frazer", "open", true, true))
    )
