package com.codefathers.knotdemo

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

/** Demo Shop: a pretend store that works offline. Nothing is sent anywhere. */
class ShopActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.shop)
        findViewById<Button>(R.id.signup).setOnClickListener { startActivity(Intent(this, SignUpActivity::class.java)) }
        findViewById<Button>(R.id.help).setOnClickListener { startActivity(Intent(this, HelpActivity::class.java)) }
    }
}

class SignUpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.signup)
        findViewById<Button>(R.id.create).setOnClickListener {
            val name = findViewById<EditText>(R.id.full_name).text.toString().trim()
            findViewById<TextView>(R.id.result).text =
                if (name.isEmpty()) "Please fill in your name." else "Welcome, $name! (Demo: no account was really made.)"
        }
    }
}

/** A two-step support flow: pick the problem, then give the details and submit. */
class HelpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.help)
        val issue = findViewById<RadioGroup>(R.id.issue)
        findViewById<Button>(R.id.next).setOnClickListener {
            if (issue.checkedRadioButtonId == View.NO_ID) {
                Toast.makeText(this, "Pick what went wrong", Toast.LENGTH_SHORT).show(); return@setOnClickListener
            }
            findViewById<View>(R.id.step_issue).visibility = View.GONE
            findViewById<View>(R.id.step_details).visibility = View.VISIBLE
        }
        findViewById<Button>(R.id.submit).setOnClickListener {
            val order = findViewById<EditText>(R.id.order_id).text.toString().trim()
            if (order.isEmpty()) { Toast.makeText(this, "Add the order ID", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            findViewById<View>(R.id.step_details).visibility = View.GONE
            findViewById<TextView>(R.id.done).apply {
                visibility = View.VISIBLE
                text = "Request raised for $order. Ticket DS-T-8812. We'll reply within 48 hours. (Demo: nothing was sent.)"
            }
        }
    }
}
