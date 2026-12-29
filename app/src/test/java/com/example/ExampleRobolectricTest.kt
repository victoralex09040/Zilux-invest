package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.ui.InvestmentViewModel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun testViewModelInstantiation() {
    val application = ApplicationProvider.getApplicationContext<Application>()
    try {
      val viewModel = InvestmentViewModel(application)
      println("ViewModel initialized successfully: $viewModel")
    } catch (e: Throwable) {
      e.printStackTrace()
      throw e
    }
  }
}
