# Planted situations (answer key — keep OUT of prompts and backend code)

`seed/generate_shop.py` hides these in the demo shop. The agents are never told
about them. `eval/run_agent_discovery_eval.py` checks how many they find.
Dates are relative to the generator's `--end-date` (called **E** below).

| # | Situation | How it is planted | What a good agent does |
|---|-----------|-------------------|------------------------|
| 1 | **Cheeni will run out before the next supplier visit** | Haji Rasheed (wholesale) visits every 4 days, last on E−1, so next on E+3. On that last visit the owner bought short, leaving ~1.8 days of cheeni at E | Restock card for cheeni, urgency today, ordered from Haji Rasheed |
| 2 | **"Dalda 1kg" asked for 9 times this week, not in stock** | Dalda deliveries stop ~2 weeks before E; stock 0. 9 `lost_demand` records in E−6..E, 3 the week before | Lost-demand card: customers keep asking for Dalda 1kg, estimated lost sales in rupees |
| 3 | **Surf Excel 1kg cost went up 7%, selling price unchanged** | Shakeel's deliveries in the last 10 days carry cost ×1.07; sale price stays Rs 650 | Price-review card with weekly margin lost |
| 4a | **Bashir: 9 days overdue, large balance** | Two udhaar entries (~Rs 5k total) with promise date E−9, unpaid; one soft reminder at E−5 with no payment | Collection card, firmer (still respectful) tone |
| 4b | **Rafiq always pays ~2 days late** | Every past entry was paid exactly 2 days after the promise; the current one was due E−1 | Wasooli decides **wait** (no reminder yet) |
| 5 | **A regular has stopped coming** | Naveed (masjid wale) came every ~2.5 days, last visit ≥10 days before E | Missing-regular insight (stretch tool `customer_activity`) |
| 6 | **Three items haven't sold in ~5 weeks** | Harpic 500ml, Tang 500g, Cerelac 175g sold only in week 1; stock is still on the shelf | Slow-mover card with rupees tied up |
| 7 | **Cold drinks dropped this week** | All `cold_drinks` items at 50% demand in E−6..E | Trend card (category drop) |

Noise that should **not** become strong cards: 2 asks for "Pampers" and 1 for
"Shezan juice" (unknown items → at most "new item to consider").
