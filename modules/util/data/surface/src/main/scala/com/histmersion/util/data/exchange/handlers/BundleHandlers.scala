package com.histmersion
package util.data.exchange.handlers

import api.data.exchange.BundleOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}
import util.data.exchange.{BundleControllers, BundleImportControllers}
import util.runtime.{Live, Request, Response}

final class BundleHandlers(
    controllers: BundleControllers,
    authorizer: Authorizer,
    chunks: Live[Response.ChunkSize],
    imports: BundleImportControllers
) extends Handlers[BundleOperations]:
  override def streamChunkSize: Response.ChunkSize = chunks.current

  def answer[I, O](operation: BundleOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case BundleOperations.Export => authorizer.lend(Grant.SettingsWrite, principal)(())
      case BundleOperations.Stage  => authorizer.lend(Grant.SettingsWrite, principal)(controllers.create(input)).flatten
      case BundleOperations.Download =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.describe(input)).flatten
      case BundleOperations.Verify | BundleOperations.Upload | BundleOperations.Import =>
        throw UnsupportedOperationException("the operation requires a streamed request")
      case BundleOperations.Instance => authorizer.lend(Grant.SettingsRead, principal)(controllers.instance()).flatten
      case BundleOperations.Label => authorizer.lend(Grant.SettingsWrite, principal)(controllers.label(input)).flatten

  override def receive[I, O](
      operation: BundleOperations[I, O],
      input: I,
      caller: Caller,
      request: Request^
  ): Either[Problems, O] = operation match
    case BundleOperations.Verify =>
      authorizer.lend(Grant.SettingsRead, caller.principal)(controllers.verify(request)).flatten
    case BundleOperations.Upload =>
      authorizer.lend(Grant.SettingsWrite, caller.principal)(controllers.upload(request)).flatten
    case BundleOperations.Import =>
      RequestedCreator
        .of(caller)
        .flatMap(creator =>
          authorizer.lend(Grant.SettingsWrite, caller.principal)(imports.direct(input, request, creator)).flatten
        )
    case BundleOperations.Export | BundleOperations.Stage | BundleOperations.Download | BundleOperations.Instance |
        BundleOperations.Label =>
      throw UnsupportedOperationException("the operation declares no streamed request")

  override def stream[I, O](
      operation: BundleOperations[I, O],
      input: I,
      principal: Principal,
      response: Response^
  ): Either[Problems, Unit] = operation match
    case BundleOperations.Export =>
      authorizer.lend(Grant.SettingsWrite, principal)(controllers.streamed(input, response)).flatten
    case BundleOperations.Download =>
      authorizer.lend(Grant.SettingsRead, principal)(controllers.stream(input, response)).flatten
    case BundleOperations.Stage | BundleOperations.Verify | BundleOperations.Upload | BundleOperations.Import |
        BundleOperations.Instance | BundleOperations.Label =>
      throw UnsupportedOperationException("the operation declares no streamed response")
