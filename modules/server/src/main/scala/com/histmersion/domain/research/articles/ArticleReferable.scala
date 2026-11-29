package com.histmersion
package domain.research.articles

import com.histmersion.domain.ItemKind
import com.histmersion.util.database.Transactor
import com.histmersion.util.identity.{AliasColumns, RecordTable, TableReferable}
import com.augustnagro.magnum.sql

final class ArticleReferable(db: Transactor) extends TableReferable(db, List(ArticleReferable.Table))

object ArticleReferable:
  val Kind: ItemKind = ItemKind("article")

  val Table: RecordTable =
    RecordTable(
      Kind,
      RecordTable.Table("articles"),
      RecordTable.Key("t.slug"),
      RecordTable.Title("t.title"),
      Some(RecordTable.Uid("t.uid")),
      Some(
        AliasColumns(sql"article_aliases", sql"alias", sql"slug")
      )
    )
