package dev.ronova.randomizer.ui

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController

/**
 * Безопасное «назад». Быстрый двойной тап по стрелке раньше вызывал popBackStack() дважды:
 * первый вызов закрывал экран, второй убирал уже главный экран — и оставалось пустое приложение.
 * Теперь второй вызов игнорируется: экран ещё в анимации закрытия, а под ним последний экран стека.
 */
fun NavHostController.back() {
    if (previousBackStackEntry == null) return
    if (currentBackStackEntry?.lifecycle?.currentState != Lifecycle.State.RESUMED) return
    popBackStack()
}

/** Переход без дублей: двойной тап по кнопке не открывает один и тот же экран дважды. */
fun NavHostController.goTo(route: String) {
    navigate(route) { launchSingleTop = true }
}

/** «Назад» без проверки анимации — для служебных редиректов (например, нет сессии), но тоже не трогает последний экран. */
fun NavHostController.backNow() {
    if (previousBackStackEntry != null) popBackStack()
}
