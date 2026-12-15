package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.database.Schema
import util.runtime.Live
import util.storage.{Files, Location}

import java.time.Clock

final class LiveBundles(
    settings: Live[Bundle.Settings],
    source: Bundle.Source,
    server: Schema.Version,
    manifests: Bundle.Manifests,
    clock: Clock
) extends Bundle.Archives,
      MergePlans.Reader:
  private val codec = BundleEncoding.withManifests(manifests)
  def read[A](input: Bundle.Input^)(work: (MergePlans.Opened^ -> Either[Problems, A])^): Either[Problems, A] =
    val current = settings.current
    Files
      .temporary(Location.Scratch)(
        StoredBundles(summon[Files], source, current, server, codec, clock).read(input)(work)
      )
      .flatten
  def create(scope: Bundle.Scope): Either[Problems, Bundle.Export] =
    val current = settings.current
    source.metadata(scope).flatMap { _ =>
      Files
        .mount(Location.Bundles, current.directory)
        .flatMap(files => StoredBundles(files, source, current, server, codec, clock).create(scope))
    }
  def write(scope: Bundle.Scope, output: Bundle.Output^): Either[Problems, Bundle.Manifest] =
    val current = settings.current
    Files
      .temporary(Location.Scratch)(
        StoredBundles(summon[Files], source, current, server, codec, clock).write(scope, output)
      )
      .flatten
  def verify(input: Bundle.Input^): Either[Problems, Bundle.Verified] =
    val current = settings.current
    Files
      .temporary(Location.Scratch)(StoredBundles(summon[Files], source, current, server, codec, clock).verify(input))
      .flatten
  def upload(input: Bundle.Input^): Either[Problems, Bundle.Upload] =
    val current = settings.current
    Files
      .temporary(Location.Scratch) {
        val staged = summon[Files]
        StoredBundles(staged, source, current, server, codec, clock).upload(input).flatMap { saved =>
          Files
            .mount(Location.Bundles, current.directory)
            .flatMap(files => StoredBundles(files, source, current, server, codec, clock).retain(staged, saved))
        }
      }
      .flatten
  def describe(digest: Bundle.Digest): Either[Problems, Bundle.Export] =
    val current = settings.current
    Files
      .existing(Location.Bundles, current.directory)
      .flatMap(files => StoredBundles(files, source, current, server, codec, clock).describe(digest))
  def download[A](digest: Bundle.Digest)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
    val current = settings.current
    Files
      .existing(Location.Bundles, current.directory)
      .flatMap(files => StoredBundles(files, source, current, server, codec, clock).download(digest)(work))
