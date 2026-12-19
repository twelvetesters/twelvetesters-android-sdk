package com.twelvetesters.sdk.sample

import android.app.Activity
import android.os.Bundle
import android.widget.Button

class SecondActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_second)
        applySystemBarPadding(findViewById(R.id.root))
        findViewById<Button>(R.id.back_button).setOnClickListener { finish() }
    }
}
