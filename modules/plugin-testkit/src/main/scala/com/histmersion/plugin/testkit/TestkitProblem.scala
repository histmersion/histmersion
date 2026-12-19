package com.histmersion
package plugin.testkit

import domain.kernel.problem.{Outcome, Problem}
import plugin.api.{Plugin, Registry}
import util.http.Url
import util.storage.Root

/** Why a harness gave no answer, besides the host's own problems (a plugin that did not register is a status, not one
  * of these).
  */
enum TestkitProblem extends Problem derives CanEqual:
  /** No plugin with this id is on the test's class path. */
  case Missing(plugin: Plugin.Info.Id)

  /** The settings block is not HOCON. */
  case Unparsed(plugin: Plugin.Info.Id)

  /** A replay was asked for these URLs, which the recording does not hold: record the case again, or the plugin now
    * asks for something it did not ask for before.
    */
  case Unrecorded(urls: Vector[Url])

  /** The recording says the upstream gave no answer to this URL; replayed, the plugin sees it unreachable again. */
  case Unanswered(url: Url)

  /** A recorded exchange file cannot be read back. */
  case Unreadable(directory: Root)

  /** The plugin registered no secret vault of this id. */
  case NoVault(vault: Registry.Id)

  /** The plugin registered no source fetcher of this id. */
  case NoFetcher(fetcher: Registry.Id)

  case NoCatalogue(catalogue: Registry.Id)
  case NoGazetteer(gazetteer: Registry.Id)
  case NoRefiner(refiner: Registry.Id)

  case NoCollection(collection: Registry.Id)
  case NoMedia(collection: Registry.Id)

  /** The plugin registered no AI provider of this id. */
  case NoAi(provider: Registry.Id)

  /** `HISTMERSION_PLUGIN_HTTP` names no mode: `live`, `record` or `replay`. */
  case UnknownMode

  /** Nothing is recorded in `directory` and going to the network was not asked for: the reason to skip the test. */
  case NothingRecorded(directory: Root)

  def outcome: Outcome = this match
    case Missing(_) | NoVault(_) | NoFetcher(_) | NoCollection(_) | NoMedia(_) | NoCatalogue(_) | NoGazetteer(_) |
        NoRefiner(_) | NoAi(_) | NothingRecorded(_) =>
      Outcome.NotFound
    case Unparsed(_) | UnknownMode     => Outcome.Usage
    case Unrecorded(_) | Unreadable(_) => Outcome.Fault
    case Unanswered(_)                 => Outcome.Unreachable
