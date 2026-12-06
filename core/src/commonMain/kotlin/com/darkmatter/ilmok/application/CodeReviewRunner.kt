package com.darkmatter.ilmok.application

import com.darkmatter.ilmok.domain.ReviewAttempt
import com.darkmatter.ilmok.domain.ReviewRequest

fun interface CodeReviewRunner {
    suspend fun review(request: ReviewRequest, attempt: ReviewAttempt, codeContext: String): String
}
