package com.histmersion
package web.automation

import api.automation.models.{ModelOperations, ProvidersInfo}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.*

final class ProviderBanner(router: Router[Route], transport: Fetcher, ticks: EventStream[Unit]):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.SettingsRead].fold(div()) { allowed =>
      given Allowed[Permission.SettingsRead] = allowed
      val providers = Request.of(ModelOperations, ModelOperations.Providers, transport)
      div(
        child <-- providers.state.map(ProviderBanner.noneUsable).distinct.map {
          case false => emptyNode
          case true  =>
            div(
              Classes.of(Class.AiBanner),
              role := "alert",
              span(ProviderBanner.written(ProvidersInfo.noneLine)),
              a(
                Classes.of(Class.Btn, Class.BtnSm),
                Route.followed(Route.Research(ResearchSection.Models), router.go),
                "Switch a provider on"
              )
            )
        },
        ticks --> (_ => providers.run(())),
        onMountCallback(_ => providers.run(()))
      )
    }

object ProviderBanner:
  def noneUsable(state: Loaded[ProvidersInfo]): Boolean =
    state.shown.exists(_.noneUsable == ProvidersInfo.NoneUsable(literal = true))

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)
