package com.histmersion
package cli

import com.histmersion.api.basemap.BasemapOperations
import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.api.catalogue.places.PlacesOperations
import com.histmersion.api.data.credits.CreditOperations
import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.{Answer, Asked, Catalogue, Command, Rendered}
import com.histmersion.api.library.LibraryOperations
import com.histmersion.api.library.acquisition.AcquisitionOperations
import com.histmersion.api.personal.PersonalOperations
import com.histmersion.api.settings.SettingsOperations
import com.histmersion.api.settings.instance.InstanceOperations
import com.histmersion.cli.kernel.{Invocation, Shell}

final class CatalogueRendering private (entries: Vector[CatalogueRendering.Entry]) extends Shell.Rendering:
  def markdown(invocation: Invocation, status: Int, body: String): Option[Markdown] =
    entries.find(_.words == invocation.command.words).flatMap(_.rendered(invocation.asked, status, body))

object CatalogueRendering:
  final private class Entry(val words: Vector[Command.Word], render: (Asked, Int, String) -> Option[Markdown]):
    def rendered(asked: Asked, status: Int, body: String): Option[Markdown] = render(asked, status, body)

  private def entry[Op[_, _], I, O](catalogue: Catalogue[Op] & Rendered[Op], declared: Op[I, O]): Entry =
    val operation = catalogue.operation(declared)
    Entry(
      catalogue.words(declared),
      (asked, status, body) =>
        Answer.of(operation, status, body) match
          case Answer.Answered(value) => asked.input(operation).map(input => catalogue.markdown(declared, input, value))
          case Answer.Refused(_)      => None
          case Answer.Garbled         => None
    )

  private def of[Op[_, _]](catalogue: Catalogue[Op] & Rendered[Op]): Vector[Entry] =
    catalogue.operations.map(declared => entry(catalogue, declared.declared))

  def every: CatalogueRendering =
    CatalogueRendering(
      of(InstanceOperations) ++ of(SettingsOperations) ++ of(PersonalOperations) ++ of(PeriodsOperations) ++ of(
        PlacesOperations
      ) ++ of(CreditOperations) ++ of(LibraryOperations) ++ of(AcquisitionOperations) ++ of(BasemapOperations)
    )
