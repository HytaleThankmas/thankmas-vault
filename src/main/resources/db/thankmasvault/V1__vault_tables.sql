CREATE TABLE vault_unlocked_rods (
    player_uuid uuid NOT NULL,
    rod_id text NOT NULL,
    unlocked_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (player_uuid, rod_id)
);

CREATE TABLE vault_weapon_loadouts (
    player_uuid uuid PRIMARY KEY,
    equipped_weapon text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE vault_unlocked_weapons (
    player_uuid uuid NOT NULL,
    weapon_id text NOT NULL,
    unlocked_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (player_uuid, weapon_id)
);

CREATE TABLE vault_found_npcs (
    player_uuid uuid NOT NULL,
    npc_id text NOT NULL,
    found_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (player_uuid, npc_id)
);
