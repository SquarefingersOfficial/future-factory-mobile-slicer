package de.crysxd.pocketknife

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.crysxd.pocketknife.core.ViewModel

/** Keeps a shared [ViewModel] alive across configuration changes and closes it when the screen is gone. */
class ViewModelHolder(val viewModel: ViewModel) : androidx.lifecycle.ViewModel() {
    override fun onCleared() {
        viewModel.close()
    }
}

/** `private val home by sharedViewModel { graph.homeViewModel() }` */
inline fun <reified T : ViewModel> ComponentActivity.sharedViewModel(noinline create: () -> T): Lazy<T> = lazy {
    val factory = viewModelFactory { initializer { ViewModelHolder(create()) } }
    ViewModelProvider(this, factory)[T::class.qualifiedName!!, ViewModelHolder::class.java].viewModel as T
}
