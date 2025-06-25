package com.example.roadtripcompanion

import com.example.roadtripcompanion.MapsActivity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.roadtripcompanion.databinding.ActivityTripBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class TripActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTripBinding
    private lateinit var createTripButton: Button
    private lateinit var joinTripButton: Button
    private lateinit var tripCodeInput: EditText

    private val firestore = FirebaseFirestore.getInstance()
    private val uid = FirebaseAuth.getInstance().currentUser?.uid ?: ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTripBinding.inflate(layoutInflater)
        setContentView(binding.root)

        createTripButton = binding.createTripButton
        joinTripButton = binding.joinTripButton
        tripCodeInput = binding.tripCodeInput

        createTripButton.setOnClickListener { createTrip() }
        joinTripButton.setOnClickListener { joinTrip() }
    }

    private fun createTrip() {
        val tripId = firestore.collection("trips").document().id
        val tripData = hashMapOf(
            "createdBy" to uid,
            "members" to listOf(uid),
            "timestamp" to System.currentTimeMillis()
        )

        firestore.collection("trips").document(tripId).set(tripData)
            .addOnSuccessListener {
                saveTripLocally(tripId)
                goToMaps()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to create trip", Toast.LENGTH_SHORT).show()
            }
    }

    private fun joinTrip() {
        val code = tripCodeInput.text.toString().trim()
        if (code.isEmpty()) {
            Toast.makeText(this, "Enter a trip code", Toast.LENGTH_SHORT).show()
            return
        }

        firestore.collection("trips").document(code).get().addOnSuccessListener { doc ->
            if (doc.exists()) {
                val members = (doc.get("members") as? MutableList<*>)?.toMutableList() ?: mutableListOf()
                if (!members.contains(uid)) {
                    members.add(uid)
                    firestore.collection("trips").document(code).update("members", members)
                }
                saveTripLocally(code)
                goToMaps()
            } else {
                Toast.makeText(this, "Trip code not found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveTripLocally(tripId: String) {
        getSharedPreferences("trip_prefs", MODE_PRIVATE).edit()
            .putString("trip_id", tripId).apply()
    }

    private fun goToMaps() {
        startActivity(Intent(this, MapsActivity::class.java))
        finish()
    }
}