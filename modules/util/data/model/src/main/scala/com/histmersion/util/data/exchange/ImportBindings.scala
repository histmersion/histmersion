package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.registry.{Contribution, Registry}
import util.storage.{Key, Root}

import scala.caps.SharedCapability

object ImportBindings:
  final case class Original(root: Root, key: Key, pending: Key, blob: Bundle.Blob) derives CanEqual

  trait Blobs extends SharedCapability:
    def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]]
    def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob]
    def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A]

  trait Batch:
    def owner: Contribution.Owner
    def entries: Vector[Entry]
    def originals: Vector[Original]
    def blobs: Set[Bundle.Digest]

  export Registry.Import as Dispatch

  trait Preparation extends SharedCapability:
    def prepare(plan: MergePlanner.Result, creator: Creator, blobs: Blobs^): Either[Problems, Batch]

  trait Writer extends SharedCapability:
    def owner: Contribution.Owner
    def write(batch: Batch, dispatch: Dispatch, creator: Creator, blobs: Blobs^)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit]

  trait Prepared extends SharedCapability:
    def blobs: Report.Count
    def write[W^](writers: Vector[Writer^{W}], creator: Creator, modes: Modes)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit]

  trait Modes extends SharedCapability:
    def set(stage: Entry.Stage)(using WriteTx): Either[Problems, Unit]

  object Modes:
    final class InMemory extends Modes:
      def set(stage: Entry.Stage)(using WriteTx): Either[Problems, Unit] =
        val _ = stage
        Right(())

  trait Staging extends SharedCapability:
    def staged[A](plan: MergePlanner.Result, creator: Creator, blobs: Blobs^)(
        work: (Prepared^ -> Either[Problems, A])^
    )(using Granted.SettingsWrite): Either[Problems, A]
