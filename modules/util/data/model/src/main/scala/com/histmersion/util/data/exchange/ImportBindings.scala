package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.registry.Contribution
import util.storage.{Key, Root}

import scala.caps.SharedCapability

object ImportBindings:
  final case class Original(root: Root, key: Key, pending: Key, blob: Bundle.Blob) derives CanEqual

  trait Blobs extends SharedCapability:
    def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A]

  trait Batch:
    def owner: Contribution.Owner
    def originals: Vector[Original]

  trait Preparation extends SharedCapability:
    def prepare(plan: MergePlanner.Result, creator: Creator, blobs: Blobs^): Either[Problems, Batch]

  trait Writer extends SharedCapability:
    def owner: Contribution.Owner
    def write(batch: Batch, creator: Creator)(using WriteTx, Granted.SettingsWrite): Either[Problems, Unit]

  trait Prepared extends SharedCapability:
    def write[W^](writers: Vector[Writer^{W}], creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit]

  trait Staging extends SharedCapability:
    def staged[A](plan: MergePlanner.Result, creator: Creator, blobs: Blobs^)(
        work: (Prepared^ -> Either[Problems, A])^
    )(using Granted.SettingsWrite): Either[Problems, A]
