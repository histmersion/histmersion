package com.histmersion
package domain.automation.models

import domain.automation.agents.AgentRole
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import util.database.SharedState

trait ModelSettingsService:
  def saved: Either[Problems, ModelSettings]
  def chainSet(role: AgentRole, chain: Chain): Either[Problems, Chain]
  def chainReset(role: AgentRole): Either[Problems, ModelSettings.Reset]
  def fallthroughSet(role: AgentRole, fallthrough: Chain.Fallthrough): Either[Problems, Chain.Fallthrough]
  def fallthroughReset(role: AgentRole): Either[Problems, ModelSettings.Reset]
  def allowanceSet(allowance: Allowance): Either[Problems, Allowance]
  def allowanceReset(target: Allowance.Target): Either[Problems, ModelSettings.Reset]

object ModelSettingsService:
  trait Repository:
    def saved(using ReadTx): Either[Problems, ModelSettings]
    def chainPut(role: AgentRole, chain: Chain)(using WriteTx): Either[Problems, Unit]
    def chainDelete(role: AgentRole)(using WriteTx): Either[Problems, ModelSettings.Reset]
    def fallthroughPut(role: AgentRole, fallthrough: Chain.Fallthrough)(using WriteTx): Either[Problems, Unit]
    def fallthroughDelete(role: AgentRole)(using WriteTx): Either[Problems, ModelSettings.Reset]
    def allowancePut(allowance: Allowance)(using WriteTx): Either[Problems, Unit]
    def allowanceDelete(target: Allowance.Target)(using WriteTx): Either[Problems, ModelSettings.Reset]

  def apply(transactor: Transactor, repository: Repository): ModelSettingsService =
    Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends ModelSettingsService:
    def saved: Either[Problems, ModelSettings] = transactor.read(repository.saved)
    def chainSet(role: AgentRole, chain: Chain): Either[Problems, Chain] =
      transactor.write(repository.chainPut(role, chain)).map(_ => chain)
    def chainReset(role: AgentRole): Either[Problems, ModelSettings.Reset] =
      transactor.write(repository.chainDelete(role))
    def fallthroughSet(role: AgentRole, fallthrough: Chain.Fallthrough): Either[Problems, Chain.Fallthrough] =
      transactor.write(repository.fallthroughPut(role, fallthrough)).map(_ => fallthrough)
    def fallthroughReset(role: AgentRole): Either[Problems, ModelSettings.Reset] =
      transactor.write(repository.fallthroughDelete(role))
    def allowanceSet(allowance: Allowance): Either[Problems, Allowance] =
      transactor.write(repository.allowancePut(allowance)).map(_ => allowance)
    def allowanceReset(target: Allowance.Target): Either[Problems, ModelSettings.Reset] =
      transactor.write(repository.allowanceDelete(target))

  final class InMemory(state: SharedState[ModelSettings]) extends ModelSettingsService:
    def saved: Either[Problems, ModelSettings] = Right(state.get())

    def chainSet(role: AgentRole, chain: Chain): Either[Problems, Chain] = state.atomically {
      val _ = state.updateAndGet(settings =>
        ModelSettings(settings.chains.updated(role, Right(chain)), settings.fallthrough, settings.allowances)
      )
      Right(chain)
    }

    def chainReset(role: AgentRole): Either[Problems, ModelSettings.Reset] = state.atomically {
      val before = state.get()
      val _ =
        state.updateAndGet(settings => ModelSettings(settings.chains - role, settings.fallthrough, settings.allowances))
      Right(InMemory.reset(before.chains.contains(role)))
    }

    def fallthroughSet(role: AgentRole, fallthrough: Chain.Fallthrough): Either[Problems, Chain.Fallthrough] =
      state.atomically {
        val _ = state.updateAndGet(settings =>
          ModelSettings(settings.chains, settings.fallthrough.updated(role, fallthrough), settings.allowances)
        )
        Right(fallthrough)
      }

    def fallthroughReset(role: AgentRole): Either[Problems, ModelSettings.Reset] = state.atomically {
      val before = state.get()
      val _ =
        state.updateAndGet(settings => ModelSettings(settings.chains, settings.fallthrough - role, settings.allowances))
      Right(InMemory.reset(before.fallthrough.contains(role)))
    }

    def allowanceSet(allowance: Allowance): Either[Problems, Allowance] = state.atomically {
      val saved = ModelSettings.Saved(allowance.target.wire, Right(allowance))
      val _ = state.updateAndGet(settings =>
        ModelSettings(
          settings.chains,
          settings.fallthrough,
          (settings.allowances.filterNot(_.target == saved.target) :+ saved).sortBy(_.target)
        )
      )
      Right(allowance)
    }

    def allowanceReset(target: Allowance.Target): Either[Problems, ModelSettings.Reset] = state.atomically {
      val before = state.get()
      val _ = state.updateAndGet(settings =>
        ModelSettings(settings.chains, settings.fallthrough, settings.allowances.filterNot(_.target == target.wire))
      )
      Right(InMemory.reset(before.allowances.exists(_.target == target.wire)))
    }

  object InMemory:
    private def reset(present: Boolean): ModelSettings.Reset =
      if present then ModelSettings.Reset.Removed else ModelSettings.Reset.Unchanged
