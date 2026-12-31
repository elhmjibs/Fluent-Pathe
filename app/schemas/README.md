# Room schemas

Stage 3 enabled `exportSchema = true` with `room.schemaLocation` pointing here.
The first build (CI or local) generates
`com.example.data.local.FluentPathDatabase/4.json`; commit that generated file
so future migrations can be diffed and tested against it. Do not hand-edit
generated schema JSON.
