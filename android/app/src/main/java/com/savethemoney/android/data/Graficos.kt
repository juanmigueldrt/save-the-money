package com.savethemoney.android.data

import java.math.BigInteger

// Cuentas que comparten los gráficos nuevos (GRAFICOS.md). El dinero va en céntimos; solo el dibujo pasa a Double.

/**
 * [parte] de [total], de 0 a 100, redondeado hacia abajo: 99,9 % es 99. Sin desbordar con importes enormes. Cero si el total
 * no es positivo; nunca más de 100 ni menos de 0.
 */
fun porcentajeEntero(parte: Long, total: Long): Int {
    if (total <= 0 || parte <= 0) return 0
    if (parte >= total) return 100
    return BigInteger.valueOf(parte).multiply(BigInteger.valueOf(100)).divide(BigInteger.valueOf(total)).toInt()
}

