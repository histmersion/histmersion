package com.histmersion.util.storage

import com.histmersion.domain.kernel.capability.Io
import java.io.File

final class Directory private[storage] (private[util] val file: File) extends Io
