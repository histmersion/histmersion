package com.histmersion
package config.automation

import domain.automation.models.{Budgets, PlanPool, ReservingClient, Usage}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class SpendingConfig(budgets: SpendingConfig.BudgetBlock, providers: SpendingConfig.Providers)
    derives ConfigReader

object SpendingConfig:
  final case class BudgetBlock(
      runUsd: Budgets.Usd,
      runTokens: Usage.Tokens,
      cacheReadWeight: ReservingClient.Weight,
      dailyUsd: Budgets.Usd,
      monthlyUsd: Budgets.Usd,
      callOverheadTokens: Usage.Tokens
  ) derives ConfigReader

  final case class ApiKey(useApiKey: Boolean) derives ConfigReader:
    def login: PlanPool.Login = if useApiKey then PlanPool.Login.ApiKey else PlanPool.Login.Plan
  final case class ChatgptLogin(chatgptLogin: Boolean) derives ConfigReader
  final case class Providers(claudeCode: ApiKey, codex: ApiKey, opencode: ChatgptLogin) derives ConfigReader
  final case class Block(agents: SpendingConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  final case class Read(budgets: Budgets, logins: PlanPool.Logins)

  def read(root: Config): Either[ConfigDecodingError, Read] =
    ConfigReader[Root].from(root.root).map { read =>
      val agents = read.histmersion.agents
      val block = agents.budgets
      Read(
        budgets = Budgets(
          dailyUsd = block.dailyUsd,
          monthlyUsd = block.monthlyUsd,
          run = Budgets.PerRun(block.runUsd, block.runTokens),
          cacheRead = block.cacheReadWeight,
          overhead = block.callOverheadTokens
        ),
        logins = PlanPool.Logins(
          claudeCode = agents.providers.claudeCode.login,
          codex = agents.providers.codex.login,
          opencode = if agents.providers.opencode.chatgptLogin then PlanPool.Login.Plan else PlanPool.Login.ApiKey
        )
      )
    }
