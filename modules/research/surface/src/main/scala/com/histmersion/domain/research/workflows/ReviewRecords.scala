package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunService
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.sources.SourceService
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}

import io.github.iltotore.iron.constraint.any.Pure

final class ReviewRecords(sources: SourceService, authorizer: Authorizer):
  def forRun(run: RunService.Record): ReviewPanel.Records = new ReviewPanel.Records:
    def record(citekey: Citekey): Option[ReviewPanel.Record] =
      authorizer
        .lend(Grant.LibraryRead, starter(run)) {
          for
            source <- sources.get(citekey)
            findings <- sources.findings(source.citekey)
            scan <- sources.scan(source.citekey)
          yield ReviewPanel.Record(
            source.citekey,
            ReviewRecords.Text.joined(
              source.summary.map(_.shown).toVector ++ findings.map(_.claim.shown) ++
                source.notes.map(_.shown).toVector ++ scan.map(_.shown).toVector
            )
          )
        }
        .flatten
        .toOption

  private def starter(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object ReviewRecords:
  private object Text extends Newtype[String, Pure]:
    private[ReviewRecords] def joined(parts: Vector[String]): ReviewPanel.Text =
      ReviewPanel.Text.lift.carried(carry(parts.mkString("\n\n")))
