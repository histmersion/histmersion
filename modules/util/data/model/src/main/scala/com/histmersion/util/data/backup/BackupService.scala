package com.histmersion
package util.data.backup

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.maintenance.Permit
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.caps.SharedCapability

trait BackupService extends SharedCapability:
  def prepare(now: Backup.Time, keep: Backup.Keep)(using Granted.SettingsWrite): Either[Problems, Backup.Prepared^]
  def create(now: Backup.Time, keep: Backup.Keep)(using Granted.SettingsWrite): Either[Problems, Backup.Result] =
    prepare(now, keep).flatMap(_.run())
  def list()(using Granted.SettingsRead): Either[Problems, Vector[Backup.Info]]
  def status()(using Granted.SettingsRead): Option[Backup.Status]
  def download(file: Backup.File)(using Granted.SettingsRead): Either[Problems, Backup.Download^]

object BackupService:
  def apply(archives: Backup.Archives, permit: Permit = Permit()): BackupService = Implementation(archives, permit)

  final private class Implementation(archives: Backup.Archives, permit: Permit) extends BackupService:
    private val current = AtomicReference(Option.empty[Backup.Status])
    def list()(using Granted.SettingsRead): Either[Problems, Vector[Backup.Info]] = archives.list()
    def status()(using Granted.SettingsRead): Option[Backup.Status] = current.get()
    def download(file: Backup.File)(using Granted.SettingsRead): Either[Problems, Backup.Download^] =
      archives.download(file)
    def prepare(now: Backup.Time, keep: Backup.Keep)(using Granted.SettingsWrite): Either[Problems, Backup.Prepared^] =
      val before = current.get()
      before match
        case Some(Backup.Status.Running(_, _)) => Left(NonEmptyVector.one(Backup.Refused.Busy))
        case _                                 =>
          permit.reserve(Permit.Operation.Backup) match
            case Left(problems)  => Left(problems)
            case Right(reserved) =>
              var retained = false
              try
                archives.prepare(now, keep) match
                  case Left(problems)  => Left(problems)
                  case Right(prepared) =>
                    if !current.compareAndSet(before, Some(Backup.Status.Running(prepared.file, now))) then
                      Left(NonEmptyVector.one(Backup.Refused.Busy))
                    else
                      retained = true
                      Right(Completion(prepared, current, reserved))
              finally if !retained then reserved.cancel()

  final private class Completion(
      prepared: Backup.Prepared,
      current: AtomicReference[Option[Backup.Status]],
      reserved: Permit.Reserved
  ) extends Backup.Prepared:
    private val used = AtomicBoolean(false)
    def file: Backup.File = prepared.file
    def elapsed: Backup.Elapsed = prepared.elapsed
    override def cancel(): Unit =
      if used.compareAndSet(false, true) then
        try
          prepared.cancel()
          current.set(
            Some(Backup.Status.Failed(prepared.file, prepared.elapsed, NonEmptyVector.one(Backup.Refused.Interrupted)))
          )
        finally reserved.cancel()
    def run(): Either[Problems, Backup.Result] =
      if !used.compareAndSet(false, true) then Left(NonEmptyVector.one(Backup.Refused.Busy))
      else
        reserved.run {
          var completed = false
          try
            val result = prepared.run()
            current.set(
              Some(
                result.fold(
                  problems => Backup.Status.Failed(prepared.file, prepared.elapsed, problems),
                  Backup.Status.Done(_)
                )
              )
            )
            completed = true
            result
          finally
            if !completed then
              current.set(
                Some(
                  Backup.Status.Failed(prepared.file, prepared.elapsed, NonEmptyVector.one(Backup.Refused.Interrupted))
                )
              )
        }

  final class InMemory(archives: Backup.Archives, permit: Permit = Permit()) extends BackupService:
    private val service = Implementation(archives, permit)
    def list()(using Granted.SettingsRead): Either[Problems, Vector[Backup.Info]] = service.list()
    def status()(using Granted.SettingsRead): Option[Backup.Status] = service.status()
    def download(file: Backup.File)(using Granted.SettingsRead): Either[Problems, Backup.Download^] =
      service.download(file)
    def prepare(now: Backup.Time, keep: Backup.Keep)(using Granted.SettingsWrite): Either[Problems, Backup.Prepared^] =
      service.prepare(now, keep)
