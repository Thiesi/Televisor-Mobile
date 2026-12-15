package de.networkxxiii.fernseher.account

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import de.networkxxiii.fernseher.MainActivity

/**
 * Where the browser comes back to after a sign-in (`/app/callback`) or a sign-up (`/app/registered`),
 * both App Links. It hands the answer to the app's activity with CLEAR_TOP, which also closes the Custom Tab above it, and goes.
 * The answer only counts for the sign-in this app started (its state), so an intent from elsewhere does nothing.
 */
class SignInReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(intent?.data)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
