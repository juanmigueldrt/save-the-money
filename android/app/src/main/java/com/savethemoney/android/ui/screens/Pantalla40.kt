package com.savethemoney.android.ui.screens

import androidx.compose.runtime.Composable
import com.savethemoney.android.ui.Nav

/** 40 Apuntar precio: la ficha del activo con su hoja abierta. */
@Composable
fun Pantalla40(nav: Nav, holdingId: String) = Pantalla26(nav, holdingId, apuntaPrecio = true)
