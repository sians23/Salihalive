package com.example.domain.model

import androidx.annotation.StringRes
import com.example.R

enum class ModelCategory(@StringRes val labelRes: Int) {
    FAST(R.string.model_cat_fast),
    REASONING(R.string.model_cat_reasoning),
    CODING(R.string.model_cat_coding),
    VISION(R.string.model_cat_vision),
    TRANSLATE(R.string.model_cat_translate),
    WRITING(R.string.model_cat_writing)
}
