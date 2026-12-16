package com.realstrike.ar.model

enum class Team { T, CT }

data class Player(
    val id: String,
    val name: String,
    val team: Team,
    var hp: Int = 100,
    var armor: Int = 100,
    var kills: Int = 0,
    var deaths: Int = 0,
    var isAlive: Boolean = true
)
