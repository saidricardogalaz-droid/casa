# Jueves

Asistente de voz para Android que escucha en segundo plano. Le dices
"oye jueves", suena un pitido, le das la orden y la ejecuta.

El diseño es propio y tranquilo, como un observatorio de noche: fondo azul
muy oscuro con estrellas que titilan, letras Space Grotesk (y JetBrains Mono
para la hora y los datos), tarjetas redondeadas y botones con texto normal,
sin mayúsculas gritonas. Los íconos son de línea fina, todos del mismo
trazo.

Al centro del Inicio está **el planeta de Jueves** (jueves es el día de
Júpiter): un planeta con bandas que gira, se mueve con el dedo y reacciona
a lo que pasa. Cuando escucha salen ondas, cuando piensa su luna da vueltas
rápido dejando una estela, y cuando habla late con cada palabra. **Tocarlo
activa o apaga a Jueves** (no hay otro botón para eso), y si está hablando
lo hace callar. Alrededor tiene **el pronóstico de las próximas 24 horas**:
cada hora es una barra (más alta y más ámbar si hace más calor) y una gota
si puede llover. Debajo dice la máxima, la mínima y a qué hora llueve.

Abajo hay una barra con cuatro pestañas:

- **Inicio**: saludo, hora, batería y próxima alarma, el planeta (tócalo
  para activar a Jueves), el botón Hablar, el botón para silenciarlo y las herramientas ordenadas
  por sección (cada sección dice en una línea para qué sirve):
  - **Cielo**: Apuntar al cielo, Estrellas, Estación Espacial.
  - **Tierra y clima**: Globo 3D, Lluvia 3D, Sismos.
  - **Cerca de ti**: Tiendas cerca en 3D y Mis lugares (el auto, lugares guardados y avisos al llegar, todo junto).
  - **Casa y tú**: Casa 3D, Lo que sé de ti, Notas y lista (compras para marcar y compartir).
  - **Herramientas**: Leer en voz alta, Traductor, Nivel.
  - **Tu teléfono**: Limpiar celular, con el espacio libre.
- **Chat**: le escribes como en un chat normal, o tocas el micrófono para
  dictar. Hay ideas para tocar, Jueves muestra puntitos mientras piensa y la
  respuesta aparece de a poco. Ahí quedan también las conversaciones por voz.
  Las imágenes, PDF y Word se piden aquí («hazme un PDF sobre…») y aparecen
  en el chat como una tarjeta: tocas para abrir, mantienes para compartir.
- **Ajustes**: ciudad, frase para llamarlo, Gemini, personalidad, voz y
  manejo de apps.
- **Ayuda**: todos los ejemplos ordenados por tema.

El ícono del teléfono es el mismo planeta con su anillo y su luna, sobre el
cielo de noche.

## Tiendas cerca en 3D

Le dices "¿dónde compro pan?", "farmacia cerca", "¿dónde hay un cajero?" o
"¿qué hay cerca?" (o tocas el atajo). Jueves te dice en voz alta lo más
cercano, si está abierto y hacia dónde queda, y abre **tu barrio en 3D**:
las calles, los edificios con su altura y cada lugar como una columna de luz
verde si está abierto, roja si está cerrado. Se gira con un dedo, se acerca
con dos, y al tocar una columna ves el nombre, la distancia, los minutos a
pie y el horario. Arriba eliges qué buscas (farmacia, supermercado, almacén,
panadería, ferretería, bencinera, cajero, comida, verdulería, carnicería,
botillería, librería, mascotas, tecnología, ropa, peluquería, salud,
lavandería).

- **Guíame**: pone una flecha 3D que apunta hacia el lugar mientras caminas,
  con la distancia que falta. Vibra cuando llegas.
- **Cómo llegar**: abre Google Maps con la ruta a pie.
- **Llamar**: si el lugar tiene teléfono registrado.
- **Brújula**: el mapa gira con el teléfono.
- **Estacioné aquí** / **Llévame al auto** (también por voz: "guarda dónde
  estacioné", "¿dónde dejé el auto?"): guarda el punto y después te lleva
  de vuelta con la flecha.

Los datos son de OpenStreetMap (gratis, sin cuenta). Para buscar, tu
ubicación aproximada viaja en la consulta al servidor de OpenStreetMap;
nada más. Si un negocio no está registrado ahí o no tiene horario, Jueves no
lo sabe.

## Novedades de Jueves 6

- **Jueves siempre habla**: si la voz elegida falla o tarda en partir, contesta
  con la voz del teléfono, y si esa también falla prueba con la de fábrica.
  Prefiere las voces que funcionan sin internet. Si tienes el volumen en cero,
  te avisa.
- **Conversación seguida**: después de responder te sigue escuchando unos
  segundos, así no tienes que decir «jueves» cada vez. Si te quedas callado o
  dices «gracias» o «eso es todo», vuelve a esperar «oye jueves». En el chat,
  si le hablas con el micrófono te contesta hablando y vuelve a escucharte.
  Se apaga en Ajustes > Conversación y sonidos.
- **Fotos, videos y archivos en el chat**: con el + puedes mandarle hasta 4
  cosas por mensaje (100 MB cada una): fotos, videos, PDF, Word, Excel,
  PowerPoint, texto y audio. Jueves los mira con Gemini, así que se mandan a
  Google junto con tu pregunta (los videos grandes gastan datos). Se guardan
  en la app y se pueden abrir o compartir tocándolos en el chat.
- **Documentos e imágenes de mejor calidad**: los Word ahora traen títulos
  de verdad (salen en el panel de navegación de Word), viñetas y listas
  numeradas reales, negritas, tablas, notas destacadas, fecha y número de
  página. Los PDF tienen el mismo formato, con texto justificado. Las
  imágenes se piden al doble de resolución (si el servicio no puede, sale en
  la de siempre) y con una descripción más cuidada.
- **Gemini más firme**: la respuesta llega a medida que se escribe, si un
  modelo se demora prueba otro, si se corta la conexión lo dice claro, y
  Detener corta de verdad.
- **Abrir apps desde el chat**: «pon Crunchyroll», «quiero ver Netflix»,
  «abre Prime», «abre wsp» y otros nombres cortos ya abren la app.
  «Abre los ajustes» abre los del teléfono.
- **Recordatorios con hora**: «recuérdame a las 9 llamar a mi mamá» deja una
  alarma con ese mensaje.
- **Widget** para la pantalla de inicio (hora, clima, escribir y hablar) y
  **accesos directos** al mantener apretado el ícono.
- **Interruptores, barras, casillas y elegir hora** con el estilo oscuro de
  Jueves.
- **Más estable**: si algo falla, Jueves ya no se cierra. Muestra un aviso,
  sigue funcionando y guarda el detalle en Ajustes > Hubo un error. Se
  arregló un cierre real al salir de una pantalla antes de tener la
  ubicación (Cerca de ti, Estación Espacial, Lluvia).
- **Probada en un Android simulado** (Robolectric): más de 600 toques,
  arrastres y pellizcos en todas las pantallas, con y sin internet, sin
  cierres.
- **Diseño revisado pantalla por pantalla**: nombres que ya no se montan
  (en El mundo, las estrellas, el anillo de Inicio y la Estación Espacial),
  títulos que se leen sobre el cielo y el mapa, hojas que abren desde arriba,
  «la medianoche» en vez de «las 24» y el epicentro en Sismos.
- **Alarma y Temporizador nuevos**: ruedas para elegir la hora, días de la
  semana, atajos (en 30 min, 7:00…) y cuánto falta para que suene.
- **Mis lugares**: el auto, los lugares guardados (guardar aquí, ir o
  borrar) y los avisos al llegar, todo en una sola hoja.
- **Notas y lista**: la lista de compras para marcar, sacar y compartir, y
  tus notas. Es la misma que manejas hablando.
- El planeta y los objetos 3D giran hacia donde mueves el dedo, y la ayuda
  de cada herramienta está en la burbuja «?».

- **Globo 3D** con el día y la noche de verdad, la hora de cada país y la
  Estación Espacial pasando. **Lluvia 3D** por hora para hoy y mañana.
- **Apuntar al cielo**: levantas el teléfono y te dice qué estrella,
  planeta o constelación es. **Estación Espacial**: cuándo pasa y si se ve.
- **Casa 3D**: tus luces en una casa que se toca pieza por pieza.
- **Aire y UV**: "¿necesito bloqueador?", "¿cómo está el aire?", "¿llevo
  paraguas?", "¿qué me pongo?", "¿tiendo la ropa?".
- **Avisos al llegar**: "recuérdame comprar pan cuando llegue al súper",
  "cuando salga de la casa recuérdame las llaves".
- **Buenos días** solo cuando se lo dices: hora, el día que viene, tu
  próxima alarma, cumpleaños y avisos pendientes.
- **Leer en voz alta** (pega un texto o un enlace, o elige texto en otra
  app y toca «Leer con Jueves») y **Traductor** para conversar con alguien
  en otro idioma.
- **Silenciar Jueves**: un botón arriba en Inicio, la orden «silénciate» o
  «modo colegio», y un acceso rápido en la barra del teléfono. Mientras
  está silenciado no escucha, no habla y no manda avisos.
- **Avisos privados**: por defecto, cuando le pides leer un mensaje o la
  pantalla, te lo manda como notificación en vez de decirlo en voz alta.
  Se cambia en Ajustes.
- **Limpiar celular**: fotos, videos, capturas, archivos grandes,
  descargas, documentos, audios, instaladores y apps, de lo que más pesa a
  lo que menos. Marcas, Jueves pregunta y borra. Fotos, videos y audios van
  a la papelera de Android (30 días para recuperarlos); los archivos
  sueltos se borran para siempre y te lo avisa antes. Las apps las
  desinstala Android con su propio aviso.
- **Siempre pregunta antes de actuar** (mandar un mensaje, borrar,
  desinstalar, prender equipos). Ya no se puede apagar.

### Ordenado y con más vida

- **Cinco pestañas**: Inicio quedó liviano (el planeta, Hablar y
  Escribir). **Explorar** tiene el cielo, la Tierra, el clima y lo que
  tienes cerca. **Útil** tiene «Rápido» (temporizador, alarma y linterna
  con un toque), tu casa, las herramientas y Limpiar celular. La ayuda está
  en **«¿Qué le puedo pedir?»**, bajo el estado en Inicio.
- **Varias conversaciones**: en el Chat, el **lápiz** de arriba a la derecha
  empieza una conversación nueva y las **rayitas** de la izquierda muestran
  las anteriores, con buscador. Puedes volver a cualquiera o borrarla
  (pregunta antes). En todas Jueves se acuerda de lo que sabe de ti, porque
  la memoria es una sola.
- **Avisos con el diseño de Jueves**: las preguntas como «¿Borro esta
  conversación?», las listas para elegir y los avisos cortos ya no usan el
  cuadro gris de Android. Ahora son tarjetas oscuras redondeadas, con la letra
  de la app, botones grandes en minúscula (el de borrar en rojo) y una entrada
  suave. El reloj para elegir la hora y las listas desplegables también.
- **Abrir apps al instante**: "abre Crunchyroll" o "¿puedes abrir Netflix?" abre
  la app directo, sin pasar por internet. Si Gemini se demora o falla, Jueves
  dice la causa real (demora, clave, límite o sin conexión) en vez de culpar
  siempre al internet, y no se queda pensando más de unos 40 segundos.
- **Luces de más marcas**: además de Tuya y Smart Life, Mi casa busca en tu
  wifi luces Philips Hue, WiZ, Yeelight, Govee y Shelly, sin cuentas ni
  claves. Yeelight y Govee necesitan activar el control por red local
  («Control LAN» / «LAN Control») en su app; Hue te pide apretar el botón
  redondo del puente una vez. Mantén apretada una luz para quitarla.
- **Textos sin modismos**: la app y lo que Jueves escribe quedan en español
  neutro (por ejemplo, la sección «Al tiro» de Útil ahora se llama «Rápido»).
- **Activar tocando el planeta**: en Inicio quedó solo el botón Hablar; a
  Jueves lo activas y lo apagas tocando el planeta.
- **Voces mejores**: voces Piper muy naturales que suenan sin internet,
  en Ajustes > Personaje y voz > Voces mejores (ver «Voces»).
- **Chat arreglado**: ahora es una pantalla propia, la caja para escribir
  queda fija sobre el teclado, el botón de enviar se vuelve **Detener**
  mientras Jueves piensa o escribe, y si algo tarda demasiado te avisa en vez
  de quedarse pegado. Las conversaciones largas abren rápido (muestra las
  últimas y «Ver mensajes anteriores»).
- **Si Jueves se cierra solo**: guarda qué pasó (solo en el teléfono) y en
  Ajustes aparece «Jueves se cerró solo» con un botón para copiarlo. Pégamelo
  y lo arreglo.
- **Chat más cómodo**: listas con viñetas, títulos en negrita, una flechita
  para volver a lo último si subiste a leer, y si detienes una respuesta tu
  mensaje vuelve a la caja para mandarlo de nuevo.
- **Ajustes nuevos**: una lista ordenada por grupos (Jueves, Conversación,
  Tu teléfono). Tocas una fila y entras a esa parte; la flecha de arriba te
  devuelve.
- **Chat incógnito**: el fantasmita arriba del chat abre una conversación que no se guarda, no aparece en la lista y donde Jueves no aprende ni usa lo que sabe de ti. Se borra al salir.
- **Idiomas**: en Ajustes, Idioma, eliges entre español, inglés, portugués, francés, italiano, alemán, japonés, coreano, chino y ruso. Te escucha, te habla y te responde en ese idioma usando tu clave de Gemini (sin clave sigue en español). «Oye jueves» y «cállate» se siguen diciendo en español, y las pantallas quedan en español.
- **Chat al estilo de las apps de IA**: una conversación vacía muestra los
  ojos del personaje y un saludo al centro. Tus mensajes van en burbuja y
  los de Jueves como texto limpio. La caja para escribir tiene el **+**
  (ideas), el micrófono y el botón de enviar.
- **Cielo a una hora exacta**: además de la barra, «Elegir una hora» te deja
  poner la hora justa para ver el sol y la luna.
- **Día y noche en el globo**: el mar es azul donde es de día y casi negro
  donde es de noche, y sobre el globo dice «Día» y «Noche».
- **Personajes**: en Ajustes > Personaje y voz hay diez (Jueves, Chispa,
  Mayordomo, Coach, Calma, Narrador, Robot, Ardilla, Gigante y Alien), cada
  uno en su propio cuadro, con su forma de hablar, su voz y sus ojos
  animados. Cada uno se mueve
  a su manera: Chispa y la Ardilla inquietos, Calma y el Gigante lentos, el
  Mayordomo casi quieto, el Robot a saltitos y el Alien con cada ojo por su
  lado. También por voz: "ponte en modo coach",
  "cambia a robot", "vuelve a ser Jueves".
- **Sonidos**: un pitido suave al tocar Hablar y sonidos cortos al mandar,
  silenciar o elegir. Si el teléfono está en silencio no suenan. Se apagan
  en Ajustes > Sonidos de Jueves.
- **Leer lo que le pidas**: "léeme esto:" y pegas el texto, o pegas el
  texto y terminas con "léelo por mí". También "lee la pantalla" y "léeme
  eso" (lo último que te dijo).
- **Globo**: ahora gira para cualquier lado, también de arriba abajo. Tocas
  cualquier punto y te dice dónde es, qué hora es allá, el clima, cuándo
  sale y se pone el sol y qué tan lejos queda. Sirve para saber a qué hora
  llamar a alguien, a qué hora es un partido o qué hora tiene un amigo con
  el que juegas en línea.

## Qué sabe hacer

| Tema | Ejemplos |
|---|---|
| Hora y fecha | "¿qué hora es?", "¿qué día es hoy?" |
| Clima | "dime el clima", "¿va a llover mañana?", "clima en Valparaíso" |
| Buenos días | "buenos días" te dice la hora y el clima de una vez |
| Alarmas | "pon una alarma a las 7 y media", "despiértame a las 6 de la mañana" |
| Temporizador | "temporizador de 10 minutos", "avísame en media hora" |
| Linterna | "prende la linterna", "apaga la linterna" |
| Batería | "¿cuánta batería tengo?" |
| Cuentas | "¿cuánto es 25 por 4?", "15 por ciento de 8000", "raíz cuadrada de 81" |
| Para pasar el rato | "cuéntame un chiste", "lanza una moneda", "tira un dado" |
| Música | "pon Binks' Sake", "pon música", "pausa", "siguiente", "anterior" |
| Volumen | "sube el volumen", "bájale", "volumen al 40" |
| Apps e internet | "abre WhatsApp", "busca recetas de sopaipillas" |
| Noticias | "dime las noticias", "noticias de deporte", "noticias sobre Colo-Colo" |
| Preguntas | "¿quién es Gabriela Mistral?", "¿qué es un agujero negro?" y, con Gemini, casi cualquier cosa |
| Traducir | "¿cómo se dice gracias en inglés?", "traduce buenos días al francés" |
| Monedas | "¿a cuánto está el dólar?", "20 dólares a pesos" |
| Cuenta regresiva | "¿cuánto falta para Navidad?", "¿cuánto falta para el dieciocho?" |
| Notas | "anota comprar pan", "lee mis notas", "borra mis notas" |
| Recordatorios | "recuérdame en 20 minutos sacar la ropa" |
| WhatsApp | "manda un WhatsApp a mamá diciendo que voy tarde", "dile a Pedro que ya llegué" |
| Manejar apps | "presiona Enviar", "escribe hola", "baja", "atrás", "inicio", "abre las notificaciones" |
| Voz | "voz robot", "habla más rápido", "cambia de voz", "voz argentina", "voz del teléfono" |
| Callarlo | mientras habla: "oye jueves" (te escucha de nuevo) o "cállate" |
| Dato curioso | "dime un dato curioso" |
| Imágenes | "dibuja un gato astronauta", "hazme un logo de una pizzería" |
| PDF y Word | "hazme un PDF sobre los volcanes", "hazme un Word con mis notas", "pasa eso a PDF" (guarda la última respuesta) |
| Lo que creó | "abre la última imagen", "compártelo", "borra el último PDF" |
| Convertir | "¿cuántos kilómetros son 5 millas?", "30 grados a fahrenheit" |
| Hora en el mundo | "¿qué hora es en Tokio?" |
| Decidir | "elige entre pizza o sushi", "dame un número del 1 al 100" |
| Lista de compras | "agrega leche y huevos a la lista", "¿qué hay en la lista?", "borra la lista" |
| Calendario | "agenda dentista el viernes a las 10" (tú tocas Guardar) |
| Llamar | "llama a mamá" (te deja marcado, tú tocas llamar) |
| Mapas | "llévame al mall", "¿dónde estoy?" |
| Tiendas cerca (3D) | "¿dónde compro pan?", "farmacia cerca", "¿dónde hay un cajero?", "¿qué hay cerca?" |
| Tu auto | "guarda dónde estacioné", "¿dónde dejé el auto?", "llévame al auto" |
| Cronómetro | "inicia el cronómetro", "¿cuánto lleva el cronómetro?" |
| Ajustes rápidos | "abre el wifi", "abre el bluetooth", "abre el brillo" |
| Pantalla | "resume la pantalla", "¿qué dice este mensaje?" (con Gemini y manejo de apps) |
| Instalar | "instala Duolingo": te pregunta, abre la Play Store y tú tocas Instalar |
| Desinstalar | "desinstala TikTok": te pregunta y Android muestra su aviso |
| Borrar archivos | "borra la última foto", "borra la última captura", "borra el último PDF": siempre te pregunta |
| Limpiar celular | "¿cuánto espacio me queda?", "limpia el celular", "muéstrame mis documentos" |
| Silenciar | "silénciate", "modo colegio" (se vuelve a activar desde la app o el acceso rápido) |
| Computador | "prende el computador" (lo enciende por la red, ver abajo) |
| Apagarlo | "apágate" |

Puedes unir dos órdenes con una "y": "qué hora es y dime el clima".

## Cómo conseguir el APK (con GitHub, sin instalar nada)

Hazlo desde el computador.

1. Descomprime el zip.
2. En github.com toca el **+** de arriba, "New repository", ponle de nombre
   `jueves` y márcalo como **Private**. Tiene que ser privado porque la
   carpeta trae la llave con la que se firma la app.
3. Entra al repositorio, elige "uploading an existing file" y arrastra
   **todo el contenido** de la carpeta `jueves`, incluida la carpeta
   `.github`. Confirma con "Commit changes".
   - Si `.github` no aparece (en Mac está oculta, se muestra con
     Cmd+Shift+punto), créala a mano: "Add file", "Create new file",
     nombre `.github/workflows/build.yml`, y pega el contenido de ese
     archivo.
4. Abre la pestaña **Actions**. Verás "Compilar APK" trabajando; tarda
   unos 5 minutos.
5. Cuando termine en verde, abre el repositorio desde el navegador del
   celular, entra a **Releases** y descarga `jueves.apk`. Android te
   pedirá permiso para instalar apps desde el navegador: acéptalo.

Si Actions termina en rojo, abre el paso que falló, copia el error y
pásamelo para corregirlo.

Cada vez que cambies algo y lo subas, Actions arma un APK nuevo que se
instala encima del anterior sin borrar tus ajustes.

## Primera vez en el celular

1. Abre Jueves y toca **el planeta**. Acepta micrófono y notificaciones.
   Tiene que activarse con la app abierta.
2. Toca **Permitir abrir apps** y activa el interruptor. Sin esto Android
   no deja abrir apps, alarmas ni temporizadores desde segundo plano.
   - Si el interruptor sale gris: Ajustes, Apps, Jueves, los tres puntos
     de arriba, "Permitir ajustes restringidos". Luego vuelve a intentarlo.
3. Toca **Dejar siempre encendido** para que el ahorro de batería no lo
   apague.
4. Para el clima, toca **Usar mi ubicación** (o escribe tu ciudad).
5. Antes de hablarle, prueba en la pestaña **Chat** escribiendo "qué hora
   es" y "dime el clima".

La primera vez tarda unos segundos en "Cargando el modelo de voz".

## Gemini: hacerlo más inteligente (gratis)

Sin nada extra, Jueves contesta preguntas con Wikipedia. Con Gemini
contesta casi cualquier cosa y recuerda lo que hablaron hace poco.

1. En la tarjeta **Inteligencia** toca **Sacar mi clave gratis**. Se abre
   aistudio.google.com/apikey. Entra con tu cuenta de Google y crea una
   clave. Google pide tener 18 años o más para usarla.
2. Copia la clave, pégala en **Clave de Gemini** (pestaña Ajustes) y toca
   **Guardar y probar la clave**. Debajo sale "Funciona" o qué falló.

Sin clave, Jueves solo contesta lo básico (hora, clima, Wikipedia, lo que
tiene programado). Con la clave conversa de verdad, escribe los PDF y Word
sobre cualquier tema, mejora lo que le pides dibujar y te explica la
pantalla.

**Personalidad**: en Ajustes eliges cómo te habla: Carismático (el de
siempre, cálido y con chispa), Gracioso, Serio o Motivador. Cambia tanto lo
que responde Gemini como los saludos y la conversación sin Gemini.

Es gratis con un límite diario. Si se acaba, Jueves te avisa y sigue con
Wikipedia. La clave queda solo en tu teléfono; no la subas a GitHub. "Olvida
la conversación" borra lo que recuerda.

## Manejar apps (Accesibilidad)

Para que Jueves toque botones, escriba y mande WhatsApp, Android pide
activarlo como servicio de **Accesibilidad**. Con eso Jueves puede ver lo
que hay en pantalla y tocar por ti, así que Android muestra un aviso fuerte.
Jueves solo mira la pantalla cuando le das una orden de ese tipo y no
guarda ni envía lo que ve. No lee campos de contraseña.

1. En la tarjeta **Manejar apps** toca **Activar en Accesibilidad**. Primero
   pide permiso para ver tus contactos (para encontrar a quién escribirle).
2. Busca "Jueves: manejar apps" y actívalo.
   - Si sale gris o dice "ajuste restringido": Ajustes, Apps, Jueves, los
     tres puntos de arriba, **Permitir ajustes restringidos**. Luego vuelve.

**Preguntar antes de actuar** (interruptor en la misma tarjeta, viene
encendido): antes de mandar un mensaje, tocar o escribir, Jueves dice qué va
a hacer y pregunta "¿Lo hago?". Responde "sí" o "no". Si no contestas, no lo
hace.

Si no activas Accesibilidad, WhatsApp igual funciona a medias: Jueves deja
el mensaje escrito y tú tocas enviar.

## Voces

**Voces mejores (sin internet)**: en Ajustes > Personaje y voz, abajo, está
la caja «Voces mejores». Son voces Piper, mucho más naturales que las del
teléfono, y suenan dentro de Jueves sin internet. Tocas **Bajar** (una sola
vez, mejor con wifi), y al terminar queda en uso y te saluda. Hay cinco:
Argentina (la más natural, 116 MB), México (muy natural, 67 MB), México otra
voz (67 MB), España (67 MB) y España otra voz (80 MB). **Usar** cambia entre
las que tengas, **Borrar** libera espacio y «Voz del teléfono» vuelve a la de
siempre. Se bajan desde GitHub (donde están publicadas): solo se pide el
archivo, no se manda nada tuyo. Funcionan en teléfonos de 64 bits (casi
todos los de los últimos años) y solo en español; con otro idioma, o si una
voz falla, Jueves usa la del teléfono sin que hagas nada. La primera frase
puede tardar un segundo mientras la voz se carga. «Leer en voz alta» también
usa la voz mejor, y va marcando cada frase. Los estilos (Grave, Ardilla,
Robot…) y «habla más rápido» también valen para estas voces.

En **Personaje y voz** eliges un personaje (cambia la forma de hablar, el
estilo de voz y los ojos) y abajo una de las voces en español del teléfono y un
estilo. Si dejas **Automática**, Jueves usa la más natural que tengas
(prefiere las latinas y las de mejor calidad). Las voces que dicen "natural"
o "muy natural" son las mejores. Para bajar voces gratis: Ajustes del
teléfono > Accesibilidad > Texto a voz (o Sistema > Idiomas > Salida de
texto a voz) > engranaje de "Servicios de voz de Google" > Instalar datos de
voz > Español (Estados Unidos o España) y descarga las que quieras. El
estilo (Normal, Grave, Aguda, Robot, Rápida, Tranquila, Narrador, Ardilla,
Gigante, Alienígena). **Probar voz** la escuchas de inmediato. **Bajar más voces**
abre la descarga de voces de Google; después de bajarlas aparecen en la
lista. **Interrumpirlo** (viene encendido): mientras habla puedes decir "oye
jueves" para darle otra orden, o "cállate"; también puedes tocar el planeta o
el botón **Callar** de la notificación.

## Prender el computador

Funciona con Wake-on-LAN y hay que prepararlo una sola vez:

- El computador conectado al router **por cable**.
- En la BIOS activa "Wake on LAN".
- Escribe en Ajustes de Jueves la dirección MAC de la tarjeta de red
  (en Windows: `ipconfig /all`, "Dirección física").
- El celular en el mismo wifi.

## Crear imágenes, PDF y Word

Se piden en el chat o hablando, ya no hay una pestaña aparte. Gemini
piensa el documento antes de escribirlo (tipo de documento, para quién es,
secciones, un cierre y un "Para recordar" en los resúmenes) y arma la
descripción de la imagen según para qué es (logo, fondo de pantalla,
ilustración). Los fondos de pantalla salen verticales.

- **Imágenes**: las hace Pollinations (pollinations.ai), un servicio gratis
  que no pide cuenta. Lo que pides dibujar se manda a ese servicio. Sin
  cuenta deja hacer más o menos una imagen por minuto, de 768 x 768, y
  trae una marca chica en una esquina. Si pides otra muy rápido, Jueves te
  dice que esperes un poco. Las de Gemini no se usaron porque Google las
  cobra (no tienen nivel gratis).
- **PDF y Word**: los escribe Gemini si tienes la clave; si no, los arma con
  el artículo de Wikipedia del tema. También puede guardar tus notas, la
  lista de compras o la última respuesta.
- Se guardan en **Descargas/Jueves** (PDF y Word) y en **Imágenes/Jueves**
  (fotos), y se abren solos. Para abrir un Word necesitas Word o Google
  Docs instalado. En Android 8 y 9 te pide permiso para guardar archivos.

## Instalar, desinstalar y borrar

Esto lo pregunta **siempre**, aunque "Preguntar antes de actuar" esté
apagado. Respondes "sí" o "no" (hablando o en el chat). Después:

- **Instalar**: abre la Play Store con la búsqueda. Revisas que sea la app
  correcta y tocas Instalar. Android no deja que otra app instale sola.
- **Desinstalar**: Android muestra su propio aviso y tocas Aceptar.
- **Borrar la última foto o captura**: primero, en Ajustes, toca **Permitir
  ver fotos**. Al borrar, Android muestra su aviso y tocas Permitir. Solo
  funciona en Android 11 o más nuevo.
- **Borrar lo que creó Jueves** (imágenes, PDF, Word): no necesita permiso
  extra.
- **Limpiar celular**: para fotos, videos y audios pide ver la galería.
  Para documentos y descargas, Android pide darle **Acceso a todos los
  archivos** (se abre Ajustes, activas el interruptor y vuelves). Jueves no
  entra a la carpeta Android/data, donde guardan sus cosas las otras apps.

## Permisos nuevos de Jueves 6

- **Ubicación "Permitir todo el tiempo"**: solo para que los avisos al
  llegar o salir funcionen con la app cerrada.
- **Acceso a todos los archivos**: solo para Limpiar celular, y solo si
  quieres ver documentos y descargas.
- **Acceso rápido "Silenciar Jueves"**: baja la barra de arriba, toca el
  lápiz y arrástralo a tus accesos.

## Lo que hay que saber

- **No está probado en un teléfono real.** El código compila contra
  Android y las órdenes están probadas con frases de ejemplo, pero cómo
  se porta en tu celular se ve recién al instalarlo.
- **"Oye jueves"**: "jueves" es una palabra común, así que el modelo de
  voz debería conocerla. Al compilar, Actions lo revisa y deja un aviso
  si no la encuentra. Puedes cambiar la frase en Ajustes.
- **Alarmas y temporizadores** se crean en la app de reloj del teléfono.
  Para apagarlas o borrarlas usa esa app.
- Para entender la orden usa el reconocimiento de voz de Google, que
  normalmente necesita internet.
- Escuchar todo el tiempo gasta batería, y Android muestra una
  notificación fija mientras está activo.
- Después de reiniciar el teléfono hay que abrir la app y tocar el planeta.
- **El mapa 3D y la flecha** usan la ubicación precisa (Android la pide la
  primera vez). La brújula depende del sensor del teléfono: si la flecha
  apunta raro, mueve el teléfono haciendo un ocho.
- **Noticias, Wikipedia, traducciones, monedas, imágenes, clima, aire y
  Gemini** usan servicios gratis por internet (Google Noticias, Wikipedia,
  MyMemory, er-api, Pollinations, Open-Meteo, CelesTrak y Gemini). Al
  clima y al aire solo va tu ubicación redondeada (más o menos 1 km).
  Cuando tocas un punto del globo, a Open-Meteo va solo ese punto. La
  órbita de la Estación Espacial viene de CelesTrak; el resto del cielo, el
  globo y los avisos al llegar se calculan en el teléfono. El mapa del
  globo es de Natural Earth (dominio público). Limpiar celular no manda
  nada a internet. No se pudieron probar en vivo al hacerla; si alguno falla,
  Jueves dice que no pudo conectarse.
- **Manejar apps** depende de cómo esté hecha cada app: si un botón no tiene
  nombre visible, Jueves puede no encontrarlo. Para WhatsApp busca el botón
  de enviar por su nombre interno.

## Enseñarle órdenes nuevas

Todo está en
`app/src/main/java/com/jueves/asistente/CommandHandler.java`, en el método
`one`. El texto llega en minúsculas y sin tildes. Por ejemplo:

```java
if (t.contains("buenas tardes")) {
    reply.done("Buenas tardes. ¿Cómo va el día?");
    return;
}
```

Los cálculos de horas, temporizadores, cuentas y los chistes están en
`TextTools.java`.

## Cómo está armado

- `AssistantService`: el servicio en segundo plano. Vosk (sin internet)
  detecta "oye jueves"; después el reconocedor de Google transcribe la
  orden y el teléfono responde en voz alta.
- `CommandHandler`: interpreta la frase y ejecuta la acción.
- `TextTools`: números, horas, duraciones, cuentas y chistes.
- `MainActivity`: las cinco pestañas (inicio, chat, crear, ajustes y
  ayuda) y sus animaciones.
- `ReactorView`: el planeta 3D con su anillo, su luna y el pronóstico
  alrededor, dibujado a mano sin librerías (cada pixel calculado).
- `GridBackgroundView`: el cielo con estrellas del fondo.
- `PlacesActivity`, `CityView`, `Places` y `Locator`: tiendas cerca en 3D,
  la flecha que guía y el auto. `Places` arma la búsqueda en OpenStreetMap
  y entiende los horarios.
- `Fonts`: las letras Space Grotesk y JetBrains Mono (licencia libre OFL,
  ver la carpeta `licencias`).
- `Prefs`: los ajustes guardados.
- `Knowledge`: noticias, Wikipedia, traducciones y monedas.
- `Gemini`: las preguntas a Gemini, con memoria corta.
- `NeuralVoice`: las voces mejores. Las baja, las desempaca y las hace
  hablar con sherpa-onnx (frase por frase, para que la primera suene de
  inmediato). Licencias en `licencias/Voces-y-motor-de-voz.txt`.
- `Voices`: voces y estilos.
- `Personality`: las cuatro personalidades y la conversación sin Gemini.
- `Creator`: hace los PDF, los Word y las imágenes, y los guarda.
- `Home` y `Lights`: Mi casa. `Home` guarda tus equipos y habla con Tuya;
  `Lights` busca y maneja Hue, WiZ, Yeelight, Govee y Shelly por tu wifi.
- `JDialog` y `Aviso`: las preguntas, listas y avisos cortos con el estilo de
  Jueves.
- `Extras`: conversiones, hora en el mundo, lista de compras, calendario,
  instalar, desinstalar y borrar.
- `JuevesAccessibility` y `AppControl`: tocar, escribir, deslizar y
  WhatsApp dentro de otras apps.
- Clima y pronóstico: open-meteo.com, gratis y sin cuenta.
- Tiendas, calles y edificios: OpenStreetMap (servidor Overpass), gratis y
  sin cuenta. Datos © colaboradores de OpenStreetMap.
