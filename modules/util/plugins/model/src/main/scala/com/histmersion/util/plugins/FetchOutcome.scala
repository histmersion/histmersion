package com.histmersion.util.plugins

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher}

enum FetchOutcome derives CanEqual:
  case Found(by: Registry.Id, file: SourceFetcher.File, before: Vector[FetchOutcome.Answer])
  case Missing(answers: Vector[FetchOutcome.Answer])

object FetchOutcome:
  final case class Answer(fetcher: Registry.Id, said: Said) derives CanEqual

  enum Said derives CanEqual:
    case Missed(absence: SourceFetcher.Absence, failure: Plugin.Failure)
    case Refused(refusal: SourceFetcher.Refusal, failure: Plugin.Failure)
    case Withheld(access: SourceFetcher.Access)
    case Failed(problems: Problems)
