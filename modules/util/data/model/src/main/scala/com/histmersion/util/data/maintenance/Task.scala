package com.histmersion
package util.data.maintenance

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Task(name: Task.Name) derives CanEqual

object Task:
  type Name = Name.T
  object Name extends Newtype[String, Pure]
