import { createContext, useContext } from 'react';
import type { CheckoutItem } from '../types';

export const CheckoutContext = createContext<(item: CheckoutItem) => void>(() => {});

/** Opens the checkout drawer from anywhere: catalog, modal or chat. */
export const useCheckout = () => useContext(CheckoutContext);
