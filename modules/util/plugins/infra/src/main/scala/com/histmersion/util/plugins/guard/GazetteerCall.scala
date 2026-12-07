package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{GazetteerPlace, GazetteerRights, GazetteerSource, Http}
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.{ProviderCalled, Staged}

final class GazetteerCall private[guard] (gazetteer: Staged.Contribution[GazetteerSource], call: PluginCall):
  def describe: Either[Problems, GazetteerCall.Description] =
    gazetteer.lend([C^] =>
      (value: GazetteerSource^{C}) =>
        call.guarded(ProviderCalled.Operation.gazetteer(ProviderCalled.Gazetteer.Describe))(
          Right(GazetteerCall.Description(value.title, value.description, value.rights))
        )
    )

  def fetch(http: Http^): Either[Problems, Vector[GazetteerPlace]] =
    gazetteer.lend([C^] =>
      (value: GazetteerSource^{C}) =>
        call.guarded(ProviderCalled.Operation.gazetteer(ProviderCalled.Gazetteer.Fetch))(value.fetch(http))
    )

object GazetteerCall:
  final case class Description(
      title: GazetteerSource.Title,
      description: GazetteerSource.Description,
      rights: GazetteerRights
  ) derives CanEqual
