# 08 Reference Links

These are the primary documentation sources developers should start from when implementing the plan.

## Backend

- Spring Boot system requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Spring Boot reference documentation: https://docs.spring.io/spring-boot/index.html
- Spring Security project page: https://spring.io/projects/spring-security

Notes:
- As of June 19, 2026, the Spring Boot system requirements page lists Spring Boot 4.1.0 as requiring at least Java 17 and supporting Java versions up to and including Java 26. Java 21 remains a good LTS baseline for this app.

## Mobile And Web UI

- React Native official docs: https://reactnative.dev/docs/getting-started
- React Native environment setup: https://reactnative.dev/docs/environment-setup
- Expo docs: https://docs.expo.dev/
- Expo web support: https://docs.expo.dev/workflow/web/
- Expo Router: https://docs.expo.dev/router/introduction/

Notes:
- React Native is the native app foundation for Android and iOS.
- Expo provides production-oriented React Native tooling and supports Android, iOS, and web targets.
- The plan still recommends a dedicated React web dashboard because operator/admin workflows are desktop-heavy.

## Payments

- Stripe Connect account types: https://docs.stripe.com/connect/accounts
- Stripe Express connected accounts: https://docs.stripe.com/connect/express-accounts
- Stripe connected-account payouts: https://docs.stripe.com/connect/payouts-connected-accounts

Notes:
- Stripe Connect Express is the recommended MVP path for operator onboarding and payout management.

## SMS And Webhooks

- Twilio messaging webhooks: https://www.twilio.com/docs/usage/webhooks/messaging-webhooks
- Twilio webhook getting started: https://www.twilio.com/docs/usage/webhooks/getting-started-twilio-webhooks
- Twilio webhook security: https://www.twilio.com/docs/usage/webhooks/webhooks-security

Notes:
- Twilio inbound messaging webhooks can send request data to your configured URL.
- Validate Twilio signatures before accepting inbound satellite messages.

## Geospatial

- PostGIS nearest-neighbor distance operator: https://postgis.net/docs/geometry_distance_knn.html
- PostGIS nearest-neighbor workshop: https://postgis.net/workshops/postgis-intro/knn.html

Notes:
- PostGIS supports index-assisted nearest-neighbor queries, which are central to dispatch.

## Push Notifications

- Firebase Cloud Messaging docs: https://firebase.google.com/docs/cloud-messaging

Notes:
- Firebase Cloud Messaging supports iOS, Android, and web notification delivery.

