package com.histmersion
package web.settings

import api.basemap.{Basemap, BasemapOperations}
import api.catalogue.events.{Event, EventCataloguesOperations}
import api.catalogue.gazetteer.{Gazetteer, GazetteerOperations}
import api.kernel.contribution.PluginStanding
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.media.imports.ImportOperations
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}

import com.raquo.laminar.api.L.*

final class ReferenceData(transport: Fetcher):
  def maps(held: Entitlements, action: Download => HtmlElement, mode: ReferenceData.Mode): HtmlElement =
    held.allowed[Permission.InstanceRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.InstanceRead] = allowed
      Panels.read("Offline maps", Request.of(BasemapOperations, BasemapOperations.Status, transport), ()) { status =>
        div(
          p(
            Classes.of(Class.Status),
            s"Area: ${Sidebar.written(status.bbox)} · ${Sidebar.written(status.freeBytes)} bytes free"
          ),
          status.hints.map(hint => p(Classes.of(Class.Status), Sidebar.written(hint))),
          status.layers.map(layer =>
            div(
              Classes.of(Class.SettingRow),
              strong(Sidebar.written(layer.layer)),
              p(
                Classes.of(Class.Status),
                if layer.present == Basemap.LayerInfo.Present.Present then "Downloaded" else "Not downloaded"
              ),
              layer.error.map(error => p(Classes.of(Class.Status, Class.StatusFailed), Sidebar.written(error))),
              action(Download.Map(layer.layer)),
              if mode == ReferenceData.Mode.Manage then removing(layer, held) else emptyNode
            )
          )
        )
      }
    }

  private def removing(layer: Basemap.LayerInfo, held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { allowed =>
      given Allowed[Permission.SettingsWrite] = allowed
      val confirmed = Var(false)
      val request = Request.of(BasemapOperations, BasemapOperations.Remove, transport)
      div(
        button(
          typ := "button",
          Classes.of(Class.Btn),
          "Remove layer",
          onClick --> (_ => confirmed.update(!_))
        ),
        child <-- confirmed.signal.map { confirming =>
          if !confirming then emptyNode
          else
            Panels.action("Confirm removal", request, () => Basemap.RemoveQuery(layer.layer, None, Basemap.Cache.Keep))(
              answer => s"Removed ${Sidebar.written(answer.bytes)} bytes."
            )
        }
      )
    }

  def background(held: Entitlements, action: Download => HtmlElement): HtmlElement =
    div(
      held.allowed[Permission.CatalogueRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.CatalogueRead] = allowed
        div(
          Panels.read("Places", Request.of(GazetteerOperations, GazetteerOperations.Sources, transport), ()) { sources =>
            div(
              sources.map(source =>
                div(
                  Classes.of(Class.SettingRow),
                  strong(Sidebar.written(source.title)),
                  p(
                    Classes.of(Class.Status),
                    source.importedVersion.fold("Not imported")(version => s"Imported ${Sidebar.written(version)}")
                  ),
                  source.licence.map(licence => p(Classes.of(Class.Muted), Sidebar.written(licence))),
                  source.citation.map(citation => p(Classes.of(Class.Muted), Sidebar.written(citation))),
                  action(Download.Places(Gazetteer.Source.lift.carried(source.key)))
                )
              )
            )
          },
          Panels.card("Bundled data", action(Download.Bundled)),
          Panels.card("Periods", action(Download.Periods), action(Download.Presets)),
          Panels.read(
            "Event catalogues",
            Request.of(EventCataloguesOperations, EventCataloguesOperations.List, transport),
            ()
          ) { catalogues =>
            div(
              catalogues.map(catalogue =>
                div(
                  Classes.of(Class.SettingRow),
                  strong(Sidebar.written(catalogue.title)),
                  p(Classes.of(Class.Muted), Sidebar.written(catalogue.licence)),
                  catalogue.standing match
                    case PluginStanding.Installed(_) =>
                      action(Download.Events(Event.Provider.lift.carried(catalogue.id)))
                    case PluginStanding.Known(_) | PluginStanding.NotInstalled =>
                      p(Classes.of(Class.Muted), Sidebar.written(catalogue.citation))
                )
              )
            )
          }
        )
      },
      held.allowed[Permission.MediaRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.MediaRead] = allowed
        Panels.read("Pictures", Request.of(ImportOperations, ImportOperations.Providers, transport), ()) { providers =>
          div(
            providers.map(provider =>
              div(
                Classes.of(Class.SettingRow),
                strong(Sidebar.written(provider.title)),
                p(Classes.of(Class.SettingDoc), Sidebar.written(provider.description)),
                p(Classes.of(Class.Muted), Sidebar.written(provider.licences)),
                provider.standing match
                  case PluginStanding.Installed(_)                           => action(Download.Pictures(provider.name))
                  case PluginStanding.Known(_) | PluginStanding.NotInstalled =>
                    p(Classes.of(Class.Muted), Sidebar.written(provider.plugin))
              )
            )
          )
        }
      }
    )

object ReferenceData:
  enum Mode derives CanEqual:
    case Manage, Choose
