package com.histmersion
package api.kernel.operation

import api.kernel.Markdown

trait Rendered[Op[_, _]]:
  def markdown[I, O](declared: Op[I, O], asked: I, answer: O): Markdown
  def received[I, O](declared: Op[I, O], answer: O): Option[Markdown] = None
