package com.histmersion.domain.kernel.creator

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match

enum Creator derives CanEqual:
  case Manual(surface: Creator.Part[Creator.Surface])
  case Automated(
      plugin: Creator.Part[Creator.Plugin],
      workflow: Creator.Part[Creator.Workflow],
      agent: Creator.Part[Creator.Agent],
      surface: Creator.Part[Creator.Surface]
  )
  case Unattributed(surface: Creator.Surface)
  case Unknown(job: Option[Creator.Job])

object Creator:
  enum Surface derives CanEqual:
    case Rest, Mcp, Cli, Web, Internal

  enum Part[+A] derives CanEqual:
    case Known(name: A)
    case Unrecorded

  enum Agent derives CanEqual:
    case Model(definition: Definition, provider: Provider, model: LanguageModel)
    case RunModels(definition: Option[Definition])
    case Code

  type NameRule = Match["[a-z][a-z0-9_-]*"]
  type ProviderRule = Match["[a-z0-9][a-z0-9_-]*"]
  type ModelRule = Match["[A-Za-z0-9][A-Za-z0-9._:/@+-]*"]

  type Plugin = Plugin.T
  object Plugin extends Newtype[String, NameRule]

  type Workflow = Workflow.T
  object Workflow extends Newtype[String, NameRule]

  type Definition = Definition.T
  object Definition extends Newtype[String, NameRule]

  type Provider = Provider.T
  object Provider extends Newtype[String, ProviderRule]

  type LanguageModel = LanguageModel.T
  object LanguageModel extends Newtype[String, ModelRule]

  type Job = Job.T
  object Job extends Newtype[String, Pure]

  def unrecorded: Creator = Unknown(job = None)
