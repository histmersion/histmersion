package com.histmersion
package util.basemap
import com.histmersion.util.problem.Problem

import com.histmersion.api.jobs.JobInfo
import com.histmersion.api.Api
import com.histmersion.util.jobs.Job
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator

trait BasemapJobs:
  def running: Option[BasemapJobs.Description]

  def guarded[A](op: BasemapJobs.Operation)(body: WritePermit ?=> Either[Api.Error, A]): Either[Api.Error, A]

  def busy(what: BasemapJobs.Target, busyCode: Option[Api.Error.Code]): Api.Error

  def start(
      kind: Job.Kind,
      about: BasemapJobs.Description,
      what: BasemapJobs.Target,
      busyCode: Option[Api.Error.Code]
  )(
      body: (BasemapJobs.Target => Unit) => Either[Problem, BasemapJobs.Description]
  )(using WritePermit)(using Creator.New): Either[Api.Error, JobInfo]

object BasemapJobs:
  type Description = Description.T
  object Description extends Newtype[String, Pure]
  type Operation = Operation.T
  object Operation extends Newtype[String, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]
