package com.histmersion
package util.data.backup.handlers

import api.data.backup.BackupOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.data.backup.BackupControllers
import util.runtime.{Live, Response}

final class BackupHandlers(controllers: BackupControllers^, authorizer: Authorizer, chunks: Live[Response.ChunkSize])
    extends Handlers[BackupOperations]:
  override def streamChunkSize: Response.ChunkSize = chunks.current

  def answer[I, O](operation: BackupOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case BackupOperations.Create   => authorizer.lend(Grant.SettingsWrite, principal)(controllers.create()).flatten
      case BackupOperations.Status   => authorizer.lend(Grant.SettingsRead, principal)(controllers.status()).flatten
      case BackupOperations.List     => authorizer.lend(Grant.SettingsRead, principal)(controllers.list()).flatten
      case BackupOperations.Download =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.metadata(input)).flatten

  override def stream[I, O](
      operation: BackupOperations[I, O],
      input: I,
      principal: Principal,
      response: Response^
  ): Either[Problems, Unit] =
    operation match
      case BackupOperations.Download =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.stream(input, response)).flatten
      case BackupOperations.Create | BackupOperations.Status | BackupOperations.List =>
        throw UnsupportedOperationException("the operation declares no streamed response")
