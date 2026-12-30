package com.histmersion
package domain.research.data

import util.data.checks.Rule
import util.data.diagnostics.Figure
import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.exchange.MergeRule
import util.data.mirror.Export
import util.data.registry.{AliasFamily, Contribution, OwnedTable}
import util.database.Schema

object ResearchProtocol:
  def notes: Export = Export(Export.Name("articles"), Export.Placement.ByType)
  def reviews: Entry.Name = Entry.Name("entities/article-reviews.ndjson")

  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("research"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.carried(Schema.Table("articles"), Kind.Article.entry, reviews),
      OwnedTable.carried(Schema.Table("article_aliases"), Entry.Name("entities/article-aliases.ndjson")),
      OwnedTable.carried(Schema.Table("article_critique_reasons"), reviews),
      OwnedTable.derived(
        Schema.Table("article_links"),
        OwnedTable.Reason("read again from each written article's body by the import's derived step")
      ),
      OwnedTable.carried(Schema.Table("article_versions"), Kind.ArticleVersion.entry),
      OwnedTable.carried(Schema.Table("review_ledgers"), reviews)
    ),
    carried = Vector(
      Entry(
        Entry.Name("entities/articles.ndjson"),
        Some(Kind.Article),
        Some(Schema.Table("articles")),
        Vector(
          Entry.Step(Entry.Stage.Rows, Entry.Rank(40)),
          Entry.Step(Entry.Stage.Rows, Entry.Rank(43)),
          Entry.Step(Entry.Stage.Derived, Entry.Rank(201))
        ),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/article-versions.ndjson"),
        Some(Kind.ArticleVersion),
        Some(Schema.Table("article_versions")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(45))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/article-aliases.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(44))),
        Vector.empty
      ),
      Entry(reviews, None, None, Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(46))), Vector.empty)
    ),
    mergeRules = Vector(
      MergeRule(
        Kind.Article,
        Some(MergeRule.Label(Schema.Table("articles"), Schema.Column("slug"))),
        MergeRule.Referable.Yes,
        MergeRule.Planning.Active
      ),
      MergeRule(Kind.ArticleVersion, None, MergeRule.Referable.No, MergeRule.Planning.Inactive)
    ),
    mirror = Vector(notes),
    checks = Vector(
      Rule(Rule.Name("dangling-article-links"), None, Rule.Order(14)),
      Rule(Rule.Name("article-filler"), None, Rule.Order(19)),
      Rule(Rule.Name("article-uncited-paragraph"), None, Rule.Order(20)),
      Rule(Rule.Name("article-thin-summary"), None, Rule.Order(21)),
      Rule(
        Rule.Name("article-critique-pairing"),
        Some(Rule.Fix(Rule.Rank(80), Rule.Selection.WhenNamed)),
        Rule.Order(22)
      ),
      Rule(Rule.Name("article-markdown"), None, Rule.Order(24))
    ),
    figures = Vector(Figure.Noun("articles")),
    aliases = Vector(
      AliasFamily(
        AliasFamily.Noun("article"),
        AliasFamily.Word("slug"),
        record = AliasFamily.Column(Schema.Table("articles"), Schema.Column("slug")),
        alias = AliasFamily.Column(Schema.Table("article_aliases"), Schema.Column("alias")),
        target = Schema.Column("slug"),
        labels = Some(Kind.Article),
        order = AliasFamily.Order(1)
      )
    )
  )
