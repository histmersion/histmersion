package com.histmersion
package server

import domain.kernel.problem.Problem
import domain.library.workflows.EnrichmentCheck
import kernel.boundary.json.NewtypeJson.given
import util.jobs.stored.StoredEntry

import hearth.kindlings.jsoniterjson.Json

final class EnrichmentWording extends RunErrors.Wording:
  def stored(problem: Problem): Option[StoredEntry] = problem match
    case quote @ EnrichmentCheck.Refused.QuoteNotInWindow(at, best) =>
      Some(
        StoredEntry(
          StoredEntry.Group("Content"),
          StoredEntry.Case("Proposal"),
          Json.obj(
            "at" -> RunErrors.json(at),
            "rule" -> Json.obj("QuoteInWindow" -> Json.obj("best" -> RunErrors.json(best)))
          ),
          StoredEntry.Text.lift.carried(EnrichmentCheck.Refused.sentence(quote))
        )
      )
    case _ => None
