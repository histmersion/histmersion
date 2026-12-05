package com.histmersion.operations.grant

import com.histmersion.api.kernel.operation.Permission
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector

final class Authorizer(policy: Authorizer.Policy):
  def permitted(principal: Principal): Vector[Grant[?]] =
    Grant.all.filter(grant => policy.permits(principal).contains(grant.name))

  def permissions(principal: Principal): Set[Permission.Name] =
    permitted(principal).map(grant => Permission.Name.lift.rewrapped(grant.name)).toSet

  def lend[A](grant: Grant[?], principal: Principal)(work: grant.Case ?=> A): Either[Problems, A] =
    if policy.permits(principal).contains(grant.name) then Right(work(using grant.minted(principal)))
    else Left(NonEmptyVector.one(Grant.Problem.NotPermitted(principal, grant.name)))

object Authorizer:
  trait Policy:
    def permits(principal: Principal): Set[Grant.Name]
