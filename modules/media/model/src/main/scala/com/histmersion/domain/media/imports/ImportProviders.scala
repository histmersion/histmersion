package com.histmersion
package domain.media.imports

import domain.kernel.problem.Problems

trait ImportProviders extends MediaJobs.Collections:
  def list: Either[Problems, Vector[ImportProvider.Info]]
  def resolve(name: ImportProvider.Name): Either[Problems, ImportProvider.Resolved]
