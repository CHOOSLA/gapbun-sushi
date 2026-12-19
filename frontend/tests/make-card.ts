import type { RestaurantCandidate } from '@/entities/restaurant/model/schema';

export const makeCard = (id: string, name: string): RestaurantCandidate => ({
  id,
  name,
  localName: name,
  category: 'ramen',
  categoryLabel: '라멘/면',
  location: { lat: 35.6896, lng: 139.7006 },
  distanceMeters: 350,
  walkingMinutes: 6,
  photos: ['/api/v1/photos?ref=mock%2Framen%2F1&w=720'],
  rating: 4.3,
  userRatingCount: 520,
  priceLabel: '¥1,000~1,500',
  isOpenNow: true,
  closesAtIso: null,
  closesAtLabel: '23:00 마감',
  isClosingSoon: false,
  googleMapsDirectionsUrl:
    'https://www.google.com/maps/dir/?api=1&destination=35.6896,139.7006&travelmode=walking',
  shortAddress: 'Shinjuku',
});
