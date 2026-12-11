package app.nodel.maps

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.BakeryDining
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.LocalBar
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.LocalPharmacy
import androidx.compose.material.icons.outlined.LocalPostOffice
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Park
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Train
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/** How a kind of place looks on Nodel's cards and map: its icon, colour and name, by OpenStreetMap's kind ("cafe"). */
object PlaceKinds {
    /** One kind's look. */
    data class Look(val icon: ImageVector, val colour: Color, val name: String)

    // The theme's own kind colours (never new ones): amber for food, red for health, the accent for shops, green, violet.
    private val T = app.nodel.core.ui.NodelTokens()
    private val FOOD = T.amber; private val HEALTH = T.danger; private val SHOP = T.link
    private val GREEN = T.ok; private val PLACE = T.violet

    /** The look of [kind], e.g. "pharmacy" → a red pharmacy cross named "Pharmacy". */
    fun look(kind: String): Look = when (kind) {
        "restaurant" -> Look(Icons.Outlined.Restaurant, FOOD, "Restaurant")
        "cafe" -> Look(Icons.Outlined.LocalCafe, FOOD, "Café")
        "pub" -> Look(Icons.Outlined.LocalBar, FOOD, "Pub")
        "bakery" -> Look(Icons.Outlined.BakeryDining, FOOD, "Bakery")
        "pharmacy", "chemist" -> Look(Icons.Outlined.LocalPharmacy, HEALTH, if (kind == "chemist") "Chemist" else "Pharmacy")
        "doctors", "doctor" -> Look(Icons.Outlined.MedicalServices, HEALTH, "GP surgery")
        "dentist" -> Look(Icons.Outlined.MedicalServices, HEALTH, "Dentist")
        "hospital", "clinic" -> Look(Icons.Outlined.LocalHospital, HEALTH, if (kind == "clinic") "Clinic" else "Hospital")
        "supermarket", "convenience" -> Look(Icons.Outlined.LocalGroceryStore, SHOP, if (kind == "supermarket") "Supermarket" else "Corner shop")
        "bank" -> Look(Icons.Outlined.AccountBalance, SHOP, "Bank")
        "post_office" -> Look(Icons.Outlined.LocalPostOffice, SHOP, "Post office")
        "hairdresser" -> Look(Icons.Outlined.ContentCut, SHOP, "Hairdresser")
        "library" -> Look(Icons.Outlined.LocalLibrary, PLACE, "Library")
        "school", "college", "university" -> Look(Icons.Outlined.School, PLACE, kind.replaceFirstChar { it.uppercase() })
        "station" -> Look(Icons.Outlined.Train, PLACE, "Station")
        "cinema", "theatre" -> Look(Icons.Outlined.Theaters, PLACE, kind.replaceFirstChar { it.uppercase() })
        "hotel" -> Look(Icons.Outlined.Hotel, PLACE, "Hotel")
        "fitness_centre", "sports_centre" -> Look(Icons.Outlined.FitnessCenter, GREEN, "Gym")
        "park" -> Look(Icons.Outlined.Park, GREEN, "Park")
        else -> Look(Icons.Outlined.Place, PLACE, kind.replace('_', ' ').replaceFirstChar { it.uppercase() })
    }

    /** The chips on the map, as Google Maps has them: a label and the kinds it looks for. */
    val CHIPS = listOf(
        Triple("Restaurants", listOf("restaurant"), "restaurants"), Triple("Cafés", listOf("cafe"), "cafés"),
        Triple("Pharmacies", listOf("pharmacy", "chemist"), "pharmacies"), Triple("Food shops", listOf("supermarket", "convenience"), "food shops"),
        Triple("Pubs", listOf("pub"), "pubs"), Triple("GPs", listOf("doctors"), "GP surgeries"), Triple("Parks", listOf("park"), "parks"),
    )
}
