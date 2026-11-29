package com.histmersion
package util.data.checks

import com.augustnagro.magnum.DbCon

final class CheckInput[A](val read: DbCon ?=> A)
