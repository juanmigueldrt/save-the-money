package com.savethemoney.android.ui

import androidx.annotation.StringRes
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos

/** Un icono que se puede poner a un pago fijo. [simbolo] es lo que se guarda, igual que en metas y categorías. */
class IconoDePago(val simbolo: String, val icono: Icono, @param:StringRes val nombre: Int)

/** Los que se pueden elegir. La lista de símbolos está en docs/decisiones/suscripciones.md. */
val ICONOS_DE_PAGO: List<IconoDePago> = listOf(
    IconoDePago("tv", Iconos.tv, R.string.icono_television),
    IconoDePago("music.note", Iconos.music, R.string.icono_musica),
    IconoDePago("dumbbell", Iconos.dumbbell, R.string.icono_gimnasio),
    IconoDePago("newspaper", Iconos.newspaper, R.string.icono_prensa),
    IconoDePago("cloud", Iconos.cloud, R.string.icono_nube),
    IconoDePago("wifi", Iconos.wifi, R.string.icono_internet),
    IconoDePago("house", Iconos.house, R.string.icono_casa),
    IconoDePago("bolt", Iconos.zap, R.string.icono_luz),
    IconoDePago("drop", Iconos.droplets, R.string.icono_agua),
    IconoDePago("car", Iconos.car, R.string.icono_coche),
    IconoDePago("bus", Iconos.bus, R.string.icono_transporte),
    IconoDePago("cart", Iconos.cart, R.string.icono_compra),
    IconoDePago("fork.knife", Iconos.utensils, R.string.icono_comida),
    IconoDePago("heart", Iconos.heart, R.string.icono_salud),
    IconoDePago("shield", Iconos.shield, R.string.icono_seguro),
    IconoDePago("briefcase", Iconos.briefcase, R.string.icono_trabajo),
    IconoDePago("gift", Iconos.gift, R.string.icono_regalo),
    IconoDePago("repeat", Iconos.repeat, R.string.icono_otro),
)

/** El icono de un pago fijo: el elegido; si no, el que dice su nombre, el de su [category] o el de su tipo. */
fun iconoPago(s: RecurringSeries, category: BudgetCategory? = null): Icono {
    ICONOS_DE_PAGO.firstOrNull { it.simbolo == s.icon }?.let { return it.icono }
    val n = s.trimmedName.lowercase()
    return when {
        s.kind == RecurringKind.Income -> Iconos.briefcase
        "agua" in n -> Iconos.droplets
        "gimnasio" in n || "gym" in n -> Iconos.dumbbell
        category?.icon != null -> iconoCategoria(category)
        s.kind == RecurringKind.Subscription -> Iconos.tv
        else -> Iconos.house
    }
}
