package com.histmersion
package server

import domain.kernel.problem.Problems
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService}
import domain.media.imports.ImportService
import util.database.{SharedMemory, SharedTransactor}

final class InMemoryImportServiceSuite extends ImportServiceContract:
  protected def withService[A](use: (ImportService, SharedTransactor) => A): A =
    val transactions = SharedMemory()
    val memory = new AssetService.Memory[MediaState]:
      def media(state: MediaState): MediaState = state
      def updated(state: MediaState, media: MediaState): MediaState = media
      def current(state: MediaState, source: Asset.Source): Either[Problems, Asset.Source] = Right(source)
      def touched(state: MediaState, source: Asset.Source, at: Asset.Time): Either[Problems, MediaState] = Right(state)
    use(ImportService.InMemory(transactions.cell(MediaState.empty), memory, TestComposition.clock), transactions)
