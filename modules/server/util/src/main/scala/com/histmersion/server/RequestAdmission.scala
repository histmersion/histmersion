package com.histmersion
package server

import api.data.maintenance.MaintenanceOperations
import api.kernel.operation.Operation
import domain.kernel.problem.Problems
import operations.registry.Admission
import util.database.Writes

final class RequestAdmission(writes: Writes.Admission) extends Admission:
  def apply[A](operation: Operation.Id)(work: => Either[Problems, A]): Either[Problems, A] =
    if operation == MaintenanceOperations.operation(MaintenanceOperations.Restore).id ||
      operation == MaintenanceOperations.operation(MaintenanceOperations.Status).id
    then work
    else writes.lease().flatMap(lease => lease(work).flatten)
