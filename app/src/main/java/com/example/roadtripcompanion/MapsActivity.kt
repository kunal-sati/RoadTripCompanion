package com.example.roadtripcompanion
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.roadtripcompanion.LocationService
import com.example.roadtripcompanion.R
import com.example.roadtripcompanion.databinding.ActivityMapsBinding
import com.example.roadtripcompanion.ChatAdapter
import com.example.roadtripcompanion.ChatMessage
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationResult

class MapsActivity : AppCompatActivity(), OnMapReadyCallback {
    private var destinationPolyline: Polyline? = null
    private lateinit var fusedLocationClient: com.google.android.gms.location.FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private val userMarkers = mutableMapOf<String, Marker>()
    private lateinit var mMap: GoogleMap
    private lateinit var binding: ActivityMapsBinding
    private lateinit var destinationText: TextView
    private lateinit var distanceText: TextView
    private lateinit var etaText: TextView
    private lateinit var memberListText: TextView

    private lateinit var signalBreak: Button
    private lateinit var signalHelp: Button
    private lateinit var signalReached: Button
    private lateinit var leaveTripButton: Button
    private lateinit var endTripButton: Button
    private lateinit var firestore: FirebaseFirestore
    private lateinit var uid: String
    private lateinit var locationRequest: LocationRequest



    // Chat UI
    private lateinit var chatInput: android.widget.EditText
    private lateinit var sendMessageButton: Button
    //private lateinit var chatMessages: TextView
    private lateinit var chatRecyclerView: androidx.recyclerview.widget.RecyclerView
    private lateinit var chatAdapter: ChatAdapter


    companion object {
        private const val LOCATION_PERMISSION_REQUEST_CODE = 1
    }

    private lateinit var tripId: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tripId = getSharedPreferences("trip_prefs", MODE_PRIVATE).getString("trip_id", null) ?: run {
            Toast.makeText(this, "No trip selected", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        startService(Intent(this, LocationService::class.java))

        binding = ActivityMapsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        signalBreak = findViewById(R.id.signalBreak)
        signalHelp = findViewById(R.id.signalHelp)
        signalReached = findViewById(R.id.signalReached)
        leaveTripButton = findViewById(R.id.leaveTripButton)
        endTripButton = findViewById(R.id.endTripButton)
        // Toggle visibility of End Trip button based on leadership
        firestore.collection("trips").document(tripId).get().addOnSuccessListener {
            if (it.getString("createdBy") == uid) {
                endTripButton.visibility = android.view.View.VISIBLE
            } else {
                endTripButton.visibility = android.view.View.GONE
            }
        }

        leaveTripButton.setOnClickListener {
            firestore.collection("trips").document(tripId).get().addOnSuccessListener { doc ->
                val members = (doc["members"] as? MutableList<*>)?.filter { it != uid }
                firestore.collection("trips").document(tripId).update("members", members)
                finish()
            }
        }

        endTripButton.setOnClickListener {
            firestore.collection("trips").document(tripId).delete().addOnSuccessListener {
                Toast.makeText(this, "Trip ended", Toast.LENGTH_SHORT).show()
                finish()
            }
        }

        // Chat view refs
        chatInput = findViewById(R.id.chatInput)
        sendMessageButton = findViewById(R.id.sendMessageButton)
        chatRecyclerView = findViewById(R.id.chatRecyclerView)
        chatAdapter = ChatAdapter()
        chatRecyclerView.adapter = chatAdapter
        chatRecyclerView.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        destinationText = findViewById(R.id.destinationText)
        distanceText = findViewById(R.id.distanceText)
        etaText = findViewById(R.id.etaText)
        memberListText = findViewById(R.id.memberListText)

        locationRequest = com.google.android.gms.location.LocationRequest.create().apply {
            interval = 10000  // 10 seconds
            fastestInterval = 5000  // Minimum delay
            priority = com.google.android.gms.location.LocationRequest.PRIORITY_HIGH_ACCURACY
        }

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                super.onLocationResult(locationResult)
                for (location in locationResult.locations) {
                    uploadLocationToFirebase(location.latitude, location.longitude)
                }
            }
        }

        // Firebase Anonymous Sign-In
        FirebaseAuth.getInstance().signInAnonymously()
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    // Signed in successfully
                } else {
                    // Handle error
                }
            }

        // Removed duplicate/shadow declarations of firestore and uid

        fun sendSignal(type: String) {
            val signal = mapOf(
                "type" to type,
                "timestamp" to System.currentTimeMillis()
            )
            firestore.collection("trips")
                .document(tripId ?: return)
                .collection("signals")
                .document(uid)
                .set(signal)
        }

        signalBreak.setOnClickListener { sendSignal("BREAK") }
        signalHelp.setOnClickListener { sendSignal("HELP") }
        signalReached.setOnClickListener { sendSignal("REACHED") }

        // --- Chat logic ---
        sendMessageButton.setOnClickListener {
            val messageText = chatInput.text.toString().trim()
            val sender = FirebaseAuth.getInstance().currentUser?.uid ?: return@setOnClickListener
            if (messageText.isNotEmpty()) {
                val message = mapOf(
                    "uid" to sender,
                    "text" to messageText,
                    "timestamp" to System.currentTimeMillis()
                )
                FirebaseFirestore.getInstance()
                    .collection("trips").document(tripId ?: return@setOnClickListener)
                    .collection("messages").add(message)
                chatInput.text.clear()
            }
        }

        FirebaseFirestore.getInstance()
            .collection("trips").document(tripId ?: return)
            .collection("messages")
            .orderBy("timestamp")
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    val messageList = mutableListOf<ChatMessage>()
                    val firestore = FirebaseFirestore.getInstance()
                    val tasks = snapshot.documents.mapNotNull { doc ->
                        val uid = doc.getString("uid") ?: return@mapNotNull null
                        val text = doc.getString("text") ?: ""
                        firestore.collection("users").document(uid).get().continueWith { task ->
                            val name = task.result?.getString("name") ?: uid.take(6)
                            ChatMessage(uid, name, text)
                        }
                    }
                    com.google.android.gms.tasks.Tasks.whenAllComplete(tasks).addOnSuccessListener {
                        messageList.addAll(tasks.mapNotNull { it.result })
                        chatAdapter.updateMessages(messageList)
                        chatRecyclerView.scrollToPosition(chatAdapter.itemCount - 1)
                    }
                }
            }
        // --- end chat logic ---

        // Load the map
        val mapFragment = supportFragmentManager
            .findFragmentById(R.id.map) as SupportMapFragment
        mapFragment.getMapAsync(this)

        firestore.collection("trips").document(tripId ?: return)
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null && snapshot.exists()) {
                    val members = snapshot.get("members") as? List<*>
                    if (members != null) {
                        memberListText.text = members.joinToString(separator = "\n") { "• $it" }
                    }
                }
            }

        firestore.collection("trips")
            .document(tripId ?: return@onCreate)
            .collection("signals")
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    for (doc in snapshot.documents) {
                        val senderId = doc.id
                        if (senderId != uid) {
                            val type = doc.getString("type")
                            if (type != null) {
                                Toast.makeText(this, "Signal from $senderId: $type", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
    }

    override fun onMapReady(googleMap: GoogleMap) {
        mMap = googleMap
        checkLocationPermission()

        val fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        fusedLocationClient.lastLocation.addOnSuccessListener { location ->
            location?.let {
                val userLatLng = LatLng(it.latitude, it.longitude)
                mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(userLatLng, 15f))

                // Upload location to Firestore
                val firestore = FirebaseFirestore.getInstance()
                val currentUser: FirebaseUser? = FirebaseAuth.getInstance().currentUser
                val locationMap = mapOf(
                    "latitude" to it.latitude,
                    "longitude" to it.longitude,
                    "timestamp" to System.currentTimeMillis()
                )
                firestore.collection("trips").document(tripId)
                    .collection("locations")
                    .document(currentUser?.uid ?: "unknown")
                    .set(locationMap)
            }
        }
        listenForOtherUsers()
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, mainLooper)
        }

        mMap.setOnMapLongClickListener { latLng ->
            val currentUser = FirebaseAuth.getInstance().currentUser?.uid
            val firestore = FirebaseFirestore.getInstance()

            firestore.collection("trips").document(tripId ?: return@setOnMapLongClickListener)
                .get().addOnSuccessListener { doc ->
                    if (doc.exists() && doc.getString("createdBy") == currentUser) {
                        val destination = mapOf("lat" to latLng.latitude, "lng" to latLng.longitude)
                        firestore.collection("trips").document(tripId!!).update("destination", destination)
                    } else {
                        Toast.makeText(this, "Only the trip leader can set destination", Toast.LENGTH_SHORT).show()
                    }
                }
        }

        FirebaseFirestore.getInstance().collection("trips")
            .document(tripId ?: return)
            .addSnapshotListener { snapshot, error ->
                if (snapshot != null && snapshot.exists()) {
                    val dest = snapshot.get("destination") as? Map<*, *>
                    val lat = dest?.get("lat") as? Double
                    val lng = dest?.get("lng") as? Double
                    if (lat != null && lng != null) {
                        val destinationLatLng = LatLng(lat, lng)
                        mMap.addMarker(MarkerOptions().position(destinationLatLng).title("Trip Destination"))
                    }
                }
            }
    }
    private fun listenForOtherUsers() {
        val firestore = FirebaseFirestore.getInstance()
        val currentUser = FirebaseAuth.getInstance().currentUser

        firestore.collection("trips").document(tripId).collection("locations")
            .addSnapshotListener { snapshots, e ->
                if (e != null || snapshots == null) return@addSnapshotListener

                for (doc in snapshots.documents) {
                    val userId = doc.id
                    if (userId == currentUser?.uid) continue  // Don't show your own marker

                    val lat = doc.getDouble("latitude")
                    val lng = doc.getDouble("longitude")

                    if (lat != null && lng != null) {
                        val position = LatLng(lat, lng)

                        // Update or add marker
                        val marker = userMarkers[userId]
                        if (marker != null) {
                            marker.position = position
                        } else {
                            val newMarker = mMap.addMarker(
                                MarkerOptions().position(position).title("Car: $userId")
                            )
                            if (newMarker != null) {
                                userMarkers[userId] = newMarker
                                // Draw route from current location to the destination (other user)
                                val currentUserMarker = userMarkers[currentUser?.uid]
                                val currentLocation = currentUserMarker?.position ?: mMap.cameraPosition.target
                                drawRouteToDestination(currentLocation, position)
                            }
                        }
                    }
                }
            }
    }

    private fun drawRouteToDestination(origin: LatLng, destination: LatLng) {
        CoroutineScope(Dispatchers.IO).launch {
            val apiKey = "YOUR_API_KEY"
            val url = "https://maps.googleapis.com/maps/api/directions/json?" +
                    "origin=${origin.latitude},${origin.longitude}&" +
                    "destination=${destination.latitude},${destination.longitude}&" +
                    "key=$apiKey"

            val result = URL(url).readText()
            val json = JSONObject(result)
            val routes = json.getJSONArray("routes")
            if (routes.length() > 0) {
                val points = mutableListOf<LatLng>()
                val steps = routes.getJSONObject(0)
                    .getJSONArray("legs").getJSONObject(0)
                    .getJSONArray("steps")

                for (i in 0 until steps.length()) {
                    val polyline = steps.getJSONObject(i)
                        .getJSONObject("polyline")
                        .getString("points")
                    points.addAll(decodePolyline(polyline))
                }

                withContext(Dispatchers.Main) {
                    destinationPolyline?.remove()
                    destinationPolyline = mMap.addPolyline(
                        PolylineOptions()
                            .addAll(points)
                            .color(ContextCompat.getColor(this@MapsActivity, com.example.roadtripcompanion.R.color.purple_500))
                            .width(12f)
                    )

                    val leg = routes.getJSONObject(0).getJSONArray("legs").getJSONObject(0)
                    val distance = leg.getJSONObject("distance").getString("text")
                    val duration = leg.getJSONObject("duration").getString("text")
                    Toast.makeText(
                        this@MapsActivity,
                        "Distance: $distance, ETA: $duration",
                        Toast.LENGTH_LONG
                    ).show()
                    binding.destinationText.text = "Destination: ${destination.latitude}, ${destination.longitude}"
                    binding.distanceText.text = "Distance: $distance"
                    binding.etaText.text = "ETA: $duration"
                }
            }
        }
    }

    private fun decodePolyline(encoded: String): List<LatLng> {
        val poly = ArrayList<LatLng>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0

        while (index < len) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlat = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lat += dlat

            shift = 0
            result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlng = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lng += dlng

            val latLng = LatLng(lat.toDouble() / 1E5, lng.toDouble() / 1E5)
            poly.add(latLng)
        }

        return poly
    }

    private fun checkLocationPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
                LOCATION_PERMISSION_REQUEST_CODE
            )
        } else {
            enableUserLocation()
        }
    }

    private fun enableUserLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            mMap.isMyLocationEnabled = true
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            enableUserLocation()
        }
    }

    private fun uploadLocationToFirebase(latitude: Double, longitude: Double) {
        val currentUser = FirebaseAuth.getInstance().currentUser
        val firestore = FirebaseFirestore.getInstance()

        val locationMap = mapOf(
            "latitude" to latitude,
            "longitude" to longitude,
            "timestamp" to System.currentTimeMillis()
        )

        firestore.collection("trips").document(tripId)
            .collection("locations")
            .document(currentUser?.uid ?: "unknown")
            .set(locationMap)
    }
    override fun onPause() {
        super.onPause()
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }
    override fun onResume() {
        super.onResume()
        if (::fusedLocationClient.isInitialized &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            val locationRequest = LocationRequest.create().apply {
                interval = 10000
                fastestInterval = 5000
                priority = LocationRequest.PRIORITY_HIGH_ACCURACY
            }
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, mainLooper)
        }
    }
}