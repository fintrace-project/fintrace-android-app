package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.seed_accessories
import com.github.melancholic.fintrace.feature.manage.resources.seed_appliances
import com.github.melancholic.fintrace.feature.manage.resources.seed_attractions
import com.github.melancholic.fintrace.feature.manage.resources.seed_beauty_salon
import com.github.melancholic.fintrace.feature.manage.resources.seed_bonus
import com.github.melancholic.fintrace.feature.manage.resources.seed_cafes
import com.github.melancholic.fintrace.feature.manage.resources.seed_car_service
import com.github.melancholic.fintrace.feature.manage.resources.seed_cash
import com.github.melancholic.fintrace.feature.manage.resources.seed_cashback
import com.github.melancholic.fintrace.feature.manage.resources.seed_celebrations
import com.github.melancholic.fintrace.feature.manage.resources.seed_charity
import com.github.melancholic.fintrace.feature.manage.resources.seed_cinema
import com.github.melancholic.fintrace.feature.manage.resources.seed_clothes
import com.github.melancholic.fintrace.feature.manage.resources.seed_cosmetics
import com.github.melancholic.fintrace.feature.manage.resources.seed_current
import com.github.melancholic.fintrace.feature.manage.resources.seed_delivery
import com.github.melancholic.fintrace.feature.manage.resources.seed_dental
import com.github.melancholic.fintrace.feature.manage.resources.seed_doctor
import com.github.melancholic.fintrace.feature.manage.resources.seed_documents
import com.github.melancholic.fintrace.feature.manage.resources.seed_education
import com.github.melancholic.fintrace.feature.manage.resources.seed_entertainment
import com.github.melancholic.fintrace.feature.manage.resources.seed_excursions
import com.github.melancholic.fintrace.feature.manage.resources.seed_family
import com.github.melancholic.fintrace.feature.manage.resources.seed_fees
import com.github.melancholic.fintrace.feature.manage.resources.seed_fees_and_taxes
import com.github.melancholic.fintrace.feature.manage.resources.seed_fines
import com.github.melancholic.fintrace.feature.manage.resources.seed_fitness
import com.github.melancholic.fintrace.feature.manage.resources.seed_flights
import com.github.melancholic.fintrace.feature.manage.resources.seed_flowers
import com.github.melancholic.fintrace.feature.manage.resources.seed_food
import com.github.melancholic.fintrace.feature.manage.resources.seed_freelance
import com.github.melancholic.fintrace.feature.manage.resources.seed_fuel
import com.github.melancholic.fintrace.feature.manage.resources.seed_gifts
import com.github.melancholic.fintrace.feature.manage.resources.seed_groceries
import com.github.melancholic.fintrace.feature.manage.resources.seed_hairdresser
import com.github.melancholic.fintrace.feature.manage.resources.seed_health
import com.github.melancholic.fintrace.feature.manage.resources.seed_hobbies
import com.github.melancholic.fintrace.feature.manage.resources.seed_home
import com.github.melancholic.fintrace.feature.manage.resources.seed_hotels
import com.github.melancholic.fintrace.feature.manage.resources.seed_insurance
import com.github.melancholic.fintrace.feature.manage.resources.seed_interest
import com.github.melancholic.fintrace.feature.manage.resources.seed_internet
import com.github.melancholic.fintrace.feature.manage.resources.seed_investments
import com.github.melancholic.fintrace.feature.manage.resources.seed_jewelry
import com.github.melancholic.fintrace.feature.manage.resources.seed_kids
import com.github.melancholic.fintrace.feature.manage.resources.seed_mobile_phone
import com.github.melancholic.fintrace.feature.manage.resources.seed_museums
import com.github.melancholic.fintrace.feature.manage.resources.seed_parking
import com.github.melancholic.fintrace.feature.manage.resources.seed_partner
import com.github.melancholic.fintrace.feature.manage.resources.seed_personal_care
import com.github.melancholic.fintrace.feature.manage.resources.seed_pets
import com.github.melancholic.fintrace.feature.manage.resources.seed_pharmacy
import com.github.melancholic.fintrace.feature.manage.resources.seed_public_transport
import com.github.melancholic.fintrace.feature.manage.resources.seed_relatives
import com.github.melancholic.fintrace.feature.manage.resources.seed_rent
import com.github.melancholic.fintrace.feature.manage.resources.seed_rental_income
import com.github.melancholic.fintrace.feature.manage.resources.seed_repairs
import com.github.melancholic.fintrace.feature.manage.resources.seed_restaurants
import com.github.melancholic.fintrace.feature.manage.resources.seed_salary
import com.github.melancholic.fintrace.feature.manage.resources.seed_savings
import com.github.melancholic.fintrace.feature.manage.resources.seed_software
import com.github.melancholic.fintrace.feature.manage.resources.seed_souvenirs
import com.github.melancholic.fintrace.feature.manage.resources.seed_streaming
import com.github.melancholic.fintrace.feature.manage.resources.seed_subscriptions
import com.github.melancholic.fintrace.feature.manage.resources.seed_taxes
import com.github.melancholic.fintrace.feature.manage.resources.seed_taxi
import com.github.melancholic.fintrace.feature.manage.resources.seed_transfer
import com.github.melancholic.fintrace.feature.manage.resources.seed_transport
import com.github.melancholic.fintrace.feature.manage.resources.seed_travel
import com.github.melancholic.fintrace.feature.manage.resources.seed_utilities
import org.jetbrains.compose.resources.StringResource

internal class Seed(
    val name: StringResource,
    val icon: String,
    val children: List<Seed> = emptyList(),
)

// The web UI's own (workspace-draft.ts), name for name and icon for icon, the most used first: change both.
internal val DEFAULT_EXPENSE = listOf(
    Seed(
        Res.string.seed_food,
        "icon.food.restaurant",
        listOf(
            Seed(Res.string.seed_groceries, "icon.food.groceries"),
            Seed(Res.string.seed_cafes, "icon.food.cafe"),
            Seed(Res.string.seed_restaurants, "icon.food.restaurant"),
            Seed(Res.string.seed_delivery, "icon.food.delivery"),
        ),
    ),
    Seed(
        Res.string.seed_home,
        "icon.home.house",
        listOf(
            Seed(Res.string.seed_rent, "icon.home.rent"),
            Seed(Res.string.seed_utilities, "icon.home.utilities"),
            Seed(Res.string.seed_internet, "icon.home.internet"),
            Seed(Res.string.seed_mobile_phone, "icon.home.phone"),
            Seed(Res.string.seed_repairs, "icon.home.repair"),
            Seed(Res.string.seed_appliances, "icon.home.appliances"),
        ),
    ),
    Seed(
        Res.string.seed_transport,
        "icon.transport.vehicle",
        listOf(
            Seed(Res.string.seed_fuel, "icon.transport.fuel"),
            Seed(Res.string.seed_public_transport, "icon.transport.public-transport"),
            Seed(Res.string.seed_taxi, "icon.transport.taxi"),
            Seed(Res.string.seed_parking, "icon.transport.parking"),
            Seed(Res.string.seed_car_service, "icon.transport.car-service"),
        ),
    ),
    Seed(
        Res.string.seed_health,
        "icon.health.medical",
        listOf(
            Seed(Res.string.seed_pharmacy, "icon.health.pharmacy"),
            Seed(Res.string.seed_doctor, "icon.health.doctor"),
            Seed(Res.string.seed_dental, "icon.health.dental"),
            Seed(Res.string.seed_fitness, "icon.health.fitness"),
        ),
    ),
    Seed(
        Res.string.seed_family,
        "icon.family.relatives",
        listOf(
            Seed(Res.string.seed_kids, "icon.family.kids"),
            Seed(Res.string.seed_pets, "icon.family.pets"),
            Seed(Res.string.seed_partner, "icon.family.partner"),
            Seed(Res.string.seed_relatives, "icon.family.relatives"),
        ),
    ),
    Seed(
        Res.string.seed_personal_care,
        "icon.personal.beauty",
        listOf(
            Seed(Res.string.seed_hairdresser, "icon.personal.beauty"),
            Seed(Res.string.seed_cosmetics, "icon.shopping.purchases"),
            Seed(Res.string.seed_beauty_salon, "icon.personal.beauty"),
            Seed(Res.string.seed_accessories, "icon.shopping.accessories"),
            Seed(Res.string.seed_jewelry, "icon.shopping.jewelry"),
        ),
    ),
    Seed(Res.string.seed_clothes, "icon.shopping.clothes"),
    Seed(
        Res.string.seed_entertainment,
        "icon.entertainment.events",
        listOf(
            Seed(Res.string.seed_cinema, "icon.entertainment.cinema"),
            Seed(Res.string.seed_hobbies, "icon.leisure.hobby"),
        ),
    ),
    Seed(
        Res.string.seed_subscriptions,
        "icon.online.subscriptions",
        listOf(
            Seed(Res.string.seed_streaming, "icon.online.streaming"),
            Seed(Res.string.seed_software, "icon.online.software"),
        ),
    ),
    Seed(
        Res.string.seed_travel,
        "icon.travel.trip",
        listOf(
            Seed(Res.string.seed_hotels, "icon.travel.hotel"),
            Seed(Res.string.seed_flights, "icon.transport.flight"),
            Seed(Res.string.seed_excursions, "icon.travel.sightseeing"),
            Seed(Res.string.seed_attractions, "icon.entertainment.attractions"),
            Seed(Res.string.seed_museums, "icon.travel.museum"),
            Seed(Res.string.seed_souvenirs, "icon.giving.gift"),
            Seed(Res.string.seed_documents, "icon.personal.documents"),
        ),
    ),
    Seed(
        Res.string.seed_gifts,
        "icon.giving.gift",
        listOf(
            Seed(Res.string.seed_celebrations, "icon.entertainment.party"),
            Seed(Res.string.seed_flowers, "icon.leisure.flowers"),
            Seed(Res.string.seed_charity, "icon.giving.charity"),
        ),
    ),
    Seed(Res.string.seed_education, "icon.leisure.education"),
    Seed(
        Res.string.seed_fees_and_taxes,
        "icon.finance.taxes",
        listOf(
            Seed(Res.string.seed_taxes, "icon.finance.taxes"),
            Seed(Res.string.seed_insurance, "icon.finance.insurance"),
            Seed(Res.string.seed_fees, "icon.finance.fees"),
            Seed(Res.string.seed_fines, "icon.finance.fines"),
        ),
    ),
)

internal val DEFAULT_INCOME = listOf(
    Seed(Res.string.seed_salary, "icon.work.salary"),
    Seed(Res.string.seed_bonus, "icon.work.bonus"),
    Seed(Res.string.seed_freelance, "icon.work.freelance"),
    Seed(Res.string.seed_transfer, "icon.finance.exchange"),
    Seed(Res.string.seed_gifts, "icon.giving.gift"),
    Seed(Res.string.seed_interest, "icon.finance.interest"),
    Seed(Res.string.seed_cashback, "icon.finance.cashback"),
    Seed(Res.string.seed_investments, "icon.finance.investment"),
    Seed(Res.string.seed_rental_income, "icon.work.rental"),
)

internal val DEFAULT_ACCOUNTS = listOf(
    Seed(Res.string.seed_current, "icon.finance.card"),
    Seed(Res.string.seed_savings, "icon.finance.safe"),
    Seed(Res.string.seed_cash, "icon.finance.cash"),
)
