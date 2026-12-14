package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaUse(
    target: MediaTarget.Id,
    item: MediaItem,
    rank: MediaUse.Rank,
    statement: Option[MediaUse.Statement] = None,
    wikidata: Option[WikidataId] = None,
    basis: Option[MediaUse.Basis] = None,
    note: Option[MediaUse.Note] = None
) derives CanEqual

object MediaUse:
  type Rank = Rank.T
  object Rank extends Plugin.Value[Int]
  type Statement = Statement.T
  object Statement extends Plugin.Value[String]
  type Basis = Basis.T
  object Basis extends Plugin.Value[String]
  type Note = Note.T
  object Note extends Plugin.Value[String]
