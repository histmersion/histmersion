package com.histmersion
package util.data.exchange

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.maintenance.Permit

import scala.caps.SharedCapability

trait BundleService extends SharedCapability:
  def write(scope: Bundle.Scope, output: Bundle.Output^)(using Granted.SettingsWrite): Either[Problems, Bundle.Manifest]
  def verify(input: Bundle.Input^)(using Granted.SettingsRead): Either[Problems, Bundle.Verified]
  def upload(input: Bundle.Input^)(using Granted.SettingsWrite): Either[Problems, Bundle.Upload]
  def create(scope: Bundle.Scope)(using Granted.SettingsWrite): Either[Problems, Bundle.Export]
  def describe(digest: Bundle.Digest)(using Granted.SettingsRead): Either[Problems, Bundle.Export]
  def download[A](digest: Bundle.Digest)(work: (Bundle.Input^ -> Either[Problems, A])^)(using
      Granted.SettingsRead
  ): Either[Problems, A]

object BundleService:
  def apply(archives: Bundle.Archives, permit: Permit = Permit()): BundleService = Implementation(archives, permit)

  final private class Implementation(archives: Bundle.Archives, permit: Permit) extends BundleService:
    def write(scope: Bundle.Scope, output: Bundle.Output^)(using
        Granted.SettingsWrite
    ): Either[Problems, Bundle.Manifest] =
      permit(Permit.Operation.Bundle)(archives.write(scope, output))
    def verify(input: Bundle.Input^)(using Granted.SettingsRead): Either[Problems, Bundle.Verified] =
      archives.verify(input)
    def upload(input: Bundle.Input^)(using Granted.SettingsWrite): Either[Problems, Bundle.Upload] =
      permit(Permit.Operation.Bundle)(archives.upload(input))
    def create(scope: Bundle.Scope)(using Granted.SettingsWrite): Either[Problems, Bundle.Export] =
      permit(Permit.Operation.Bundle)(archives.create(scope))
    def describe(digest: Bundle.Digest)(using Granted.SettingsRead): Either[Problems, Bundle.Export] =
      archives.describe(digest)
    def download[A](digest: Bundle.Digest)(work: (Bundle.Input^ -> Either[Problems, A])^)(using
        Granted.SettingsRead
    ): Either[Problems, A] = archives.download(digest)(work)

  final class InMemory(archives: Bundle.Archives, permit: Permit = Permit()) extends BundleService:
    private val service = Implementation(archives, permit)
    def write(scope: Bundle.Scope, output: Bundle.Output^)(using
        Granted.SettingsWrite
    ): Either[Problems, Bundle.Manifest] =
      service.write(scope, output)
    def verify(input: Bundle.Input^)(using Granted.SettingsRead): Either[Problems, Bundle.Verified] =
      service.verify(input)
    def upload(input: Bundle.Input^)(using Granted.SettingsWrite): Either[Problems, Bundle.Upload] =
      service.upload(input)
    def create(scope: Bundle.Scope)(using Granted.SettingsWrite): Either[Problems, Bundle.Export] =
      service.create(scope)
    def describe(digest: Bundle.Digest)(using Granted.SettingsRead): Either[Problems, Bundle.Export] =
      service.describe(digest)
    def download[A](digest: Bundle.Digest)(work: (Bundle.Input^ -> Either[Problems, A])^)(using
        Granted.SettingsRead
    ): Either[Problems, A] = service.download(digest)(work)
