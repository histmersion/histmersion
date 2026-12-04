package com.histmersion.util.process

import com.histmersion.util.storage.Content

final case class Ran(exit: ExitCode, output: Content)
