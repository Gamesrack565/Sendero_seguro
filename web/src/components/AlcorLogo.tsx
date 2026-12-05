import React from 'react';

interface AlcorLogoProps {
  /** Alto en píxeles. */
  alto?: number;
  /** «simbolo»: la estrella con su órbita. «completo»: símbolo, «Alcor» y «SENDERO SEGURO». */
  forma?: 'simbolo' | 'completo';
  /** Sobre fondo oscuro va en blanco. */
  sobreOscuro?: boolean;
}

/** Logo Alcor, el mismo del ícono de la app Android. */
export const AlcorLogo: React.FC<AlcorLogoProps> = ({ alto = 30, forma = 'simbolo', sobreOscuro = false }) => (
  <img
    src={`/alcor-${forma === 'simbolo' ? 'mark' : 'logo'}${sobreOscuro ? '-blanco' : ''}.svg`}
    alt={forma === 'completo' ? 'Alcor · Sendero Seguro' : ''}
    aria-hidden={forma === 'simbolo' ? true : undefined}
    style={{ height: alto, width: 'auto', display: 'block', flexShrink: 0 }}
  />
);
