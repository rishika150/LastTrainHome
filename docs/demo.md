# A walk through the application

It takes about five minutes and needs the application running, as the [README](../README.md) describes. Every time below comes from the sample timetable, so you should see the same on any working day. `frontend/e2e/demo.spec.ts` does all of this in a browser and checks each result.

| | Starting station | Available from | Home station | At home station by |
|---|---|---|---|---|
| Asha | Canal Road | 18:15 | Cargo Road | 23:15 |
| Bilal | Eastgate | 18:00 | Eastgate | 23:15 |
| Chitra | University | 18:30 | University | 00:30 the next day |

Each person needs a separate browser. Private windows work, but two private windows of the same browser usually share their cookies.

1. **Start a plan.** Open http://localhost:8095, choose the next working day, enter Asha's details and create the plan.
2. **Invite the others.** Copy the link. Open it as Bilal and as Chitra, and join. Only Asha, the host, can change the settings or remove people.
3. **Find where to meet.** Refresh Asha's page and choose "Find where to meet". Lotus Court wins, 18:44 to 22:44:30. Museum allows exactly the same time, but with more reserved travel time for one person.
4. **Look at a journey.** Open Bilal's and choose "Going home". If the 23:00 from Central Library is missed, the next train still reaches Eastgate at 23:14:30. Asha's connection has no such second chance.
5. **Be late.** As Bilal, choose "Running late" and 30 minutes. Asha's result is marked as out of date when she returns to her tab. Recalculate, and Museum is best with 3 h 47 min 30 s.
6. **Ask for too much.** As Asha, set the minimum meeting duration to 240 minutes and recalculate. It is 12 min 30 s too long, and two changes are suggested.
7. **Use a suggestion.** Review the one for Asha. The form opens with 23:25 filled in, and nothing changes until it is saved. Then there are 4 h 4 min 30 s at Central Library.
8. **Try to look in from outside.** Copy the address of the plan into a browser that has not joined. It shows nothing about the plan.

The pictures in this repository were taken on the way:

```bash
cd frontend && SCREENSHOTS=../docs/screenshots WEB_URL=http://localhost:8095 npx playwright test demo
```
